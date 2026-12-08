package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.ReporteRepositorio.ReporteBloqueado;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.MotivoRechazoProgramacion;
import co.alumbrado.reportes.dominio.Novedad;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aplica un evento del stream eventos.operaciones. ms-reportes es el único dueño del estado del reporte: cambia al
 * escuchar lo que pasó en ms-operaciones (sagas con compensación, ADR-0013). Cada evento se procesa en una
 * transacción que también guarda su event_id en evento_procesado: si llega dos veces, la segunda no hace nada.
 *
 * Entre los dos streams no hay un orden garantizado: solo se aplica una transición si está permitida desde el estado
 * actual y si el evento es de la orden que tiene el reporte (un ReparacionRegistrada atrasado no deshace un cierre).
 *
 * | Evento               | Efecto                                                             | Publica                    |
 * |----------------------|--------------------------------------------------------------------|----------------------------|
 * | RutaAsignada         | RECIBIDO → PROGRAMADO por cada orden (saga 1, T2)                   | ReporteProgramado o        |
 * |                      |                                                                    | ProgramacionRechazada (C1) |
 * | VisitaSinReparacion  | Muestra la novedad; sigue PROGRAMADO (regla 4)                      | (nada)                     |
 * | OrdenReprogramada    | Quita la novedad                                                   | (nada)                     |
 * | ReparacionRegistrada | PROGRAMADO → REPARADO (saga 2, T3); si está ANULADO, compensación  | ReporteReparado o          |
 * |                      |                                                                    | ReparacionNoAplicada       |
 * | CierreAprobado       | REPARADO → CERRADO con sus vinculados                              | ReporteCerrado             |
 * | CierreRechazado      | REPARADO → PROGRAMADO (saga 3, T2)                                  | ReporteReabierto           |
 * | OrdenCancelada       | Solo RETIRADA_POR_SUPERVISOR: PROGRAMADO → RECIBIDO (saga 6)         | ReporteDesprogramado       |
 */
@Service
public class AplicarEventoOperaciones {

    private static final Logger log = LoggerFactory.getLogger(AplicarEventoOperaciones.class);

    /** Ley 1581: el contacto del reportante se borra 6 meses después del cierre. */
    public static final int MESES_CONTACTO_TRAS_CIERRE = 6;
    public static final String RETIRADA_POR_SUPERVISOR = "RETIRADA_POR_SUPERVISOR";

    private final EventosProcesados procesados;
    private final ReporteRepositorio reportes;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public AplicarEventoOperaciones(EventosProcesados procesados, ReporteRepositorio reportes,
                                    RegistroEventos eventos, Clock reloj) {
        this.procesados = procesados;
        this.reportes = reportes;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    /** Evento leído del stream: el sobre común del catálogo de eventos. */
    public record EventoEntrante(UUID eventId, String tipo, long entidadId, int versionEntidad, Instant ocurridoEn,
                                 String actorId, String actorRol, String correlationId, JsonNode payload) {
    }

    /** @return false si el evento ya se había aplicado */
    @Transactional
    public boolean aplicar(EventoEntrante e) {
        if (!procesados.marcar(e.eventId())) {
            return false;
        }
        // El actor del historial es quien hizo el cambio en ms-operaciones (el técnico, el auditor, el supervisor).
        Identidad actor = Identidad.desdeEvento(e.actorId(), e.actorRol(), e.correlationId(), e.eventId().toString());
        Instant cuando = e.ocurridoEn() != null ? e.ocurridoEn() : reloj.instant();
        JsonNode p = e.payload();
        if (p == null || p.isNull()) {
            throw new IllegalArgumentException("Evento " + e.tipo() + " sin payload");
        }
        switch (e.tipo()) {
            case "RutaAsignada" -> rutaAsignada(p, actor, cuando);
            case "VisitaSinReparacion" -> visitaSinReparacion(p, actor, cuando);
            case "OrdenReprogramada" -> ordenReprogramada(p, actor, cuando);
            case "ReparacionRegistrada" -> reparacionRegistrada(p, actor, cuando);
            case "CierreAprobado" -> cierreAprobado(p, actor, cuando);
            case "CierreRechazado" -> cierreRechazado(p, actor, cuando);
            case "OrdenCancelada" -> ordenCancelada(p, actor, cuando);
            default -> log.debug("Evento {} sin efecto en ms-reportes", e.tipo());
        }
        return true;
    }

    // ---------- Saga 1: asignación de ruta ----------

    /** Revisa todos los reportes de la ruta en una sola transacción: programa cada uno o publica el rechazo. */
    private void rutaAsignada(JsonNode p, Identidad actor, Instant cuando) {
        JsonNode ordenes = p.get("ordenes");
        if (ordenes == null || !ordenes.isArray()) {
            throw new IllegalArgumentException("RutaAsignada sin la lista ordenes");
        }
        Long rutaId = largoONulo(p, "ruta_id");
        for (JsonNode o : ordenes) {
            long ordenId = largo(o, "orden_id");
            long reporteId = largo(o, "reporte_id");
            Optional<ReporteBloqueado> encontrado = reportes.bloquearPorId(reporteId);
            if (encontrado.isEmpty()) {
                rechazarProgramacion(reporteId, 0, ordenId, MotivoRechazoProgramacion.REPORTE_DESCONOCIDO, actor,
                        cuando);
                continue;
            }
            ReporteBloqueado r = encontrado.get();
            if (r.esPrincipal() && r.estado() == EstadoReporte.PROGRAMADO && Long.valueOf(ordenId).equals(r.ordenId())) {
                continue; // ya se había programado con esta orden
            }
            Optional<MotivoRechazoProgramacion> motivo =
                    MotivoRechazoProgramacion.evaluar(r.tipo(), r.estado(), r.luminariaId() != null);
            if (motivo.isPresent()) {
                rechazarProgramacion(r.id(), r.version(), ordenId, motivo.get(), actor, cuando);
                continue;
            }
            int version = reportes.cambiarEstado(r.id(), EstadoReporte.PROGRAMADO, ordenId, null, r.version());
            reportes.insertarHistorial(r.id(), r.estado(), EstadoReporte.PROGRAMADO,
                    rutaId == null ? "RUTA_ASIGNADA" : "RUTA_ASIGNADA " + rutaId, actor, cuando);
            Map<String, Object> payload = base(r.id(), ordenId);
            payload.put("ruta_id", rutaId);
            eventos.registrar("ReporteProgramado", r.id(), version, cuando, actor, payload);
        }
    }

    private void rechazarProgramacion(long reporteId, int version, long ordenId, MotivoRechazoProgramacion motivo,
                                      Identidad actor, Instant cuando) {
        log.info("No se programa el reporte {} de la orden {}: {}", reporteId, ordenId, motivo);
        Map<String, Object> payload = base(reporteId, ordenId);
        payload.put("motivo", motivo.name());
        eventos.registrar("ProgramacionRechazada", reporteId, version, cuando, actor, payload);
    }

    // ---------- Regla 4: visita sin reparación ----------

    private void visitaSinReparacion(JsonNode p, Identidad actor, Instant cuando) {
        long ordenId = largo(p, "orden_id");
        Optional<ReporteBloqueado> r = deLaOrden(largo(p, "reporte_id"), ordenId, EstadoReporte.PROGRAMADO);
        if (r.isEmpty()) {
            return;
        }
        String motivo = texto(p, "motivo");
        reportes.cambiarNovedad(r.get().id(), Novedad.deVisitaSinReparacion(motivo), r.get().version());
        reportes.insertarHistorial(r.get().id(), EstadoReporte.PROGRAMADO, EstadoReporte.PROGRAMADO,
                "VISITA_SIN_REPARACION " + (motivo == null ? "" : motivo).trim(), actor, cuando);
    }

    private void ordenReprogramada(JsonNode p, Identidad actor, Instant cuando) {
        long ordenId = largo(p, "orden_id");
        Optional<ReporteBloqueado> r = deLaOrden(largo(p, "reporte_id"), ordenId, EstadoReporte.PROGRAMADO);
        if (r.isEmpty() || r.get().novedad() == null) {
            return;
        }
        reportes.cambiarNovedad(r.get().id(), null, r.get().version());
        reportes.insertarHistorial(r.get().id(), EstadoReporte.PROGRAMADO, EstadoReporte.PROGRAMADO,
                "ORDEN_REPROGRAMADA", actor, cuando);
    }

    // ---------- Saga 2: cierre con evidencia (y compensación de la saga 4) ----------

    private void reparacionRegistrada(JsonNode p, Identidad actor, Instant cuando) {
        long reporteId = largo(p, "reporte_id");
        long ordenId = largo(p, "orden_id");
        Long visitaId = largoONulo(p, "visita_id");
        Optional<ReporteBloqueado> encontrado = reportes.bloquearPorId(reporteId);
        if (encontrado.isEmpty()) {
            reparacionNoAplicada(reporteId, 0, ordenId, visitaId, "REPORTE_DESCONOCIDO", actor, cuando);
            return;
        }
        ReporteBloqueado r = encontrado.get();
        if (r.esVinculado()) {
            reparacionNoAplicada(r.id(), r.version(), ordenId, visitaId, "REPORTE_VINCULADO", actor, cuando);
            return;
        }
        boolean mismaOrden = esDeLaOrden(r, ordenId);
        switch (r.estado()) {
            case PROGRAMADO -> {
                if (!mismaOrden) {
                    reparacionNoAplicada(r.id(), r.version(), ordenId, visitaId, "ORDEN_NO_VIGENTE", actor, cuando);
                    return;
                }
                int version = reportes.cambiarEstado(r.id(), EstadoReporte.REPARADO, ordenId, null, r.version());
                reportes.insertarHistorial(r.id(), EstadoReporte.PROGRAMADO, EstadoReporte.REPARADO,
                        visitaId == null ? "REPARACION_REGISTRADA" : "REPARACION_REGISTRADA visita " + visitaId,
                        actor, cuando);
                Map<String, Object> payload = base(r.id(), ordenId);
                payload.put("visita_id", visitaId);
                eventos.registrar("ReporteReparado", r.id(), version, cuando, actor, payload);
            }
            // Saga 4: la cuadrilla reparó sin señal un reporte que se anuló mientras tanto. Caso a revisar.
            case ANULADO -> reparacionNoAplicada(r.id(), r.version(), ordenId, visitaId, "REPORTE_ANULADO", actor,
                    cuando);
            // La orden se retiró (saga 6) y el reporte volvió a RECIBIDO: esa orden ya no es la del reporte.
            case RECIBIDO -> reparacionNoAplicada(r.id(), r.version(), ordenId, visitaId, "ORDEN_NO_VIGENTE", actor,
                    cuando);
            case REPARADO -> {
                if (!mismaOrden) {
                    reparacionNoAplicada(r.id(), r.version(), ordenId, visitaId, "ORDEN_NO_VIGENTE", actor, cuando);
                }
                // Con la misma orden es un evento repetido con otro event_id: no hace nada.
            }
            case CERRADO -> log.info("ReparacionRegistrada atrasada para el reporte {} ya CERRADO: se ignora", r.id());
        }
    }

    private void reparacionNoAplicada(long reporteId, int version, long ordenId, Long visitaId, String motivo,
                                      Identidad actor, Instant cuando) {
        log.info("Reparación no aplicada al reporte {} (orden {}): {}", reporteId, ordenId, motivo);
        Map<String, Object> payload = base(reporteId, ordenId);
        payload.put("visita_id", visitaId);
        payload.put("motivo", motivo);
        eventos.registrar("ReparacionNoAplicada", reporteId, version, cuando, actor, payload);
    }

    // ---------- Auditoría: aprobación y saga 3 ----------

    private void cierreAprobado(JsonNode p, Identidad actor, Instant cuando) {
        long ordenId = largo(p, "orden_id");
        Optional<ReporteBloqueado> r = deLaOrden(largo(p, "reporte_id"), ordenId, EstadoReporte.REPARADO);
        if (r.isEmpty()) {
            return;
        }
        int version = reportes.cambiarEstado(r.get().id(), EstadoReporte.CERRADO, ordenId, null, r.get().version());
        reportes.insertarHistorial(r.get().id(), EstadoReporte.REPARADO, EstadoReporte.CERRADO, "CIERRE_APROBADO",
                actor, cuando);
        reportes.programarBorradoContacto(r.get().id(),
                cuando.atZone(Fechas.ZONA).plusMonths(MESES_CONTACTO_TRAS_CIERRE).toInstant());
        Map<String, Object> payload = base(r.get().id(), ordenId);
        payload.put("visita_id", largoONulo(p, "visita_id"));
        eventos.registrar("ReporteCerrado", r.get().id(), version, cuando, actor, payload);
    }

    /** Compensación semántica: la reparación no se deshace, pero el reporte vuelve a la cuadrilla. */
    private void cierreRechazado(JsonNode p, Identidad actor, Instant cuando) {
        long ordenId = largo(p, "orden_id");
        Optional<ReporteBloqueado> r = deLaOrden(largo(p, "reporte_id"), ordenId, EstadoReporte.REPARADO);
        if (r.isEmpty()) {
            return;
        }
        int version = reportes.cambiarEstado(r.get().id(), EstadoReporte.PROGRAMADO, ordenId, Novedad.NUEVA_VISITA,
                r.get().version());
        // La observación del auditor es interna: queda en ms-operaciones, no en la novedad pública.
        reportes.insertarHistorial(r.get().id(), EstadoReporte.REPARADO, EstadoReporte.PROGRAMADO,
                "CIERRE_RECHAZADO", actor, cuando);
        Map<String, Object> payload = base(r.get().id(), ordenId);
        payload.put("visita_id", largoONulo(p, "visita_id"));
        eventos.registrar("ReporteReabierto", r.get().id(), version, cuando, actor, payload);
    }

    // ---------- Saga 6: retiro de una orden ----------

    /**
     * Solo el retiro del supervisor devuelve el reporte a RECIBIDO. Con ANULACION o REPARACION_NO_APLICADA el reporte
     * sigue ANULADO, y con PROGRAMACION_RECHAZADA conserva el estado que ya tenía (modelo de dominio).
     */
    private void ordenCancelada(JsonNode p, Identidad actor, Instant cuando) {
        if (!RETIRADA_POR_SUPERVISOR.equals(texto(p, "motivo"))) {
            return;
        }
        long ordenId = largo(p, "orden_id");
        Optional<ReporteBloqueado> r = deLaOrden(largo(p, "reporte_id"), ordenId, EstadoReporte.PROGRAMADO);
        if (r.isEmpty()) {
            return;
        }
        int version = reportes.cambiarEstado(r.get().id(), EstadoReporte.RECIBIDO, null, null, r.get().version());
        reportes.insertarHistorial(r.get().id(), EstadoReporte.PROGRAMADO, EstadoReporte.RECIBIDO,
                "ORDEN_RETIRADA", actor, cuando);
        eventos.registrar("ReporteDesprogramado", r.get().id(), version, cuando, actor, base(r.get().id(), ordenId));
    }

    // ---------- Ayudas ----------

    /**
     * El principal bloqueado si está en el estado esperado y el evento es de su orden. Si no, el evento llegó tarde o
     * es de otra orden: se registra en el log y no tiene efecto.
     */
    private Optional<ReporteBloqueado> deLaOrden(long reporteId, long ordenId, EstadoReporte esperado) {
        Optional<ReporteBloqueado> r = reportes.bloquearPorId(reporteId);
        if (r.isEmpty()) {
            log.warn("Evento de la orden {} para un reporte desconocido ({}): se ignora", ordenId, reporteId);
            return Optional.empty();
        }
        ReporteBloqueado b = r.get();
        if (!b.esPrincipal() || b.estado() != esperado || !esDeLaOrden(b, ordenId)) {
            log.info("Evento de la orden {} sin efecto en el reporte {} ({} {}, orden {})", ordenId, reporteId,
                    b.tipo(), b.estado(), b.ordenId());
            return Optional.empty();
        }
        return r;
    }

    /** Un reporte programado antes de guardar orden_id (migración V3) acepta cualquier orden. */
    private static boolean esDeLaOrden(ReporteBloqueado r, long ordenId) {
        return r.ordenId() == null || r.ordenId() == ordenId;
    }

    private static Map<String, Object> base(long reporteId, long ordenId) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("reporte_id", reporteId);
        p.put("orden_id", ordenId);
        return p;
    }

    private static long largo(JsonNode p, String campo) {
        JsonNode v = p.get(campo);
        if (v == null || v.isNull()) {
            throw new IllegalArgumentException("Falta el campo " + campo + " en el payload");
        }
        return v.asLong();
    }

    private static Long largoONulo(JsonNode p, String campo) {
        JsonNode v = p.get(campo);
        return v == null || v.isNull() ? null : v.asLong();
    }

    private static String texto(JsonNode p, String campo) {
        JsonNode v = p.get(campo);
        return v == null || v.isNull() ? null : v.asText();
    }
}
