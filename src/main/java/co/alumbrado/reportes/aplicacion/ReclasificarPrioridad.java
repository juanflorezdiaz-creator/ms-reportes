package co.alumbrado.reportes.aplicacion;

import static co.alumbrado.reportes.aplicacion.ApoyoReportes.estadoIncompatible;

import co.alumbrado.reportes.aplicacion.ReporteRepositorio.ReporteBloqueado;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.Rol;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 6: el supervisor reclasifica la prioridad de un principal en RECIBIDO o PROGRAMADO, con motivo (JS 4.2,
 * regla 2). El vencimiento se cuenta desde la creación del reporte. Un vinculado que llegue después solo puede subirla.
 */
@Service
public class ReclasificarPrioridad {

    public static final int MAXIMO_MOTIVO = 200;

    private final ReporteRepositorio reportes;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public ReclasificarPrioridad(ReporteRepositorio reportes, RegistroEventos eventos, Clock reloj) {
        this.reportes = reportes;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    public record Resultado(Prioridad prioridad, Instant venceEn) {
    }

    @Transactional
    public Resultado ejecutar(String radicado, Prioridad nueva, String motivo, Identidad identidad) {
        identidad.exigirRol(Rol.SUPERVISOR);
        String texto = ApoyoReportes.vacioANulo(motivo);
        if (nueva == null || texto == null || texto.length() > MAXIMO_MOTIVO) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "Indique la prioridad y el motivo (máximo " + MAXIMO_MOTIVO + " caracteres).", "prioridad, motivo");
        }
        ReporteBloqueado reporte = ApoyoReportes.bloquear(reportes, radicado);
        if (reporte.esVinculado()) {
            throw ApoyoReportes.esVinculado(reporte);
        }
        if (reporte.estado() != EstadoReporte.RECIBIDO && reporte.estado() != EstadoReporte.PROGRAMADO) {
            throw estadoIncompatible("Solo se reclasifica un reporte RECIBIDO o PROGRAMADO.", reporte.estado());
        }
        if (nueva == reporte.prioridad()) {
            return new Resultado(reporte.prioridad(), reporte.venceEn());
        }
        Instant venceEn = nueva.venceEn(reporte.creadoEn());
        int version = reportes.actualizarPrioridad(reporte.id(), nueva, venceEn, reporte.version());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reporte_id", reporte.id());
        payload.put("prioridad", nueva.name());
        payload.put("prioridad_anterior", reporte.prioridad().name());
        payload.put("motivo", texto);
        payload.put("vence_en", Fechas.iso(venceEn));
        eventos.registrar("ReportePriorizado", reporte.id(), version, reloj.instant(), identidad, payload);
        return new Resultado(nueva, venceEn);
    }
}
