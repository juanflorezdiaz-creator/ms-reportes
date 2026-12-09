package co.alumbrado.reportes.aplicacion;

import static co.alumbrado.reportes.aplicacion.ApoyoReportes.estadoIncompatible;

import co.alumbrado.reportes.aplicacion.ReporteRepositorio.ReporteBloqueado;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.MotivoAnulacion;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.ReglasPrioridad;
import co.alumbrado.reportes.dominio.Rol;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 5: anular un principal en RECIBIDO o PROGRAMADO (JS 2.2, JS 4.2, regla 8, saga 4 paso T1). Todo en una sola
 * transacción:
 *
 * - Sin radicado a promover: el principal pasa a ANULADO y sus vinculados se anulan con el mismo motivo.
 * - Con radicado a promover (la falla sí es real): ese vinculado queda como principal en RECIBIDO con la misma
 *   luminaria y los demás vinculados pasan a él.
 *
 * Publica ReporteAnulado y, si hubo promoción, ReporteDesvinculado y LuminariaIdentificada del promovido y un
 * ReporteVinculado por cada vinculado que pasa a él. Si había una orden activa, ms-operaciones la cancela.
 */
@Service
public class AnularReporte {

    private final ReporteRepositorio reportes;
    private final CatalogoRepositorio catalogo;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public AnularReporte(ReporteRepositorio reportes, CatalogoRepositorio catalogo, RegistroEventos eventos,
                         Clock reloj) {
        this.reportes = reportes;
        this.catalogo = catalogo;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    public record Resultado(String radicado, EstadoReporte estado, MotivoAnulacion motivo,
                            List<String> vinculadosAnulados, String radicadoPromovido) {
    }

    @Transactional
    public Resultado ejecutar(String radicado, MotivoAnulacion motivo, String radicadoAPromover, Identidad identidad) {
        identidad.exigirRol(Rol.OPERADOR, Rol.SUPERVISOR);
        if (motivo == null) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "Indique el motivo de la anulación.", "motivo");
        }
        ReporteBloqueado principal = ApoyoReportes.bloquear(reportes, radicado);
        if (principal.esVinculado()) {
            throw ApoyoReportes.esVinculado(principal);
        }
        if (principal.estado() != EstadoReporte.RECIBIDO && principal.estado() != EstadoReporte.PROGRAMADO) {
            throw estadoIncompatible("Solo se puede anular un reporte RECIBIDO o PROGRAMADO.", principal.estado());
        }
        List<ReporteBloqueado> vinculados = reportes.bloquearVinculadosDe(principal.id());
        String aPromover = ApoyoReportes.vacioANulo(radicadoAPromover);
        ReporteBloqueado promovido = null;
        if (aPromover != null) {
            promovido = vinculados.stream()
                    .filter(v -> v.radicado().valor().equals(aPromover))
                    .findFirst()
                    .orElseThrow(() -> ErrorDeNegocio.conflicto("PROMOCION_INVALIDA",
                            "El radicado a promover no es un vinculado de este principal.", aPromover));
        }

        Instant ahora = reloj.instant();
        int version = reportes.anular(principal.id(), motivo, principal.version());
        reportes.insertarHistorial(principal.id(), principal.estado(), EstadoReporte.ANULADO, motivo.name(),
                identidad, ahora);

        List<String> anulados = new ArrayList<>();
        List<Long> idsAnulados = new ArrayList<>();
        if (promovido == null) {
            reportes.anularVinculados(principal.id(), motivo);
            for (ReporteBloqueado v : vinculados) {
                anulados.add(v.radicado().valor());
                idsAnulados.add(v.id());
            }
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reporte_id", principal.id());
        payload.put("radicado", principal.radicado().valor());
        payload.put("motivo", motivo.name());
        payload.put("vinculados_ids", idsAnulados);
        payload.put("orden_id", principal.ordenId());
        eventos.registrar("ReporteAnulado", principal.id(), version, ahora, identidad, payload);

        if (promovido != null) {
            promover(principal, promovido, vinculados, identidad, ahora);
        }
        return new Resultado(principal.radicado().valor(), EstadoReporte.ANULADO, motivo, anulados,
                promovido == null ? null : promovido.radicado().valor());
    }

    /**
     * El promovido hereda la luminaria, la zona y la reincidencia del principal anulado. Su prioridad se calcula con
     * las reglas del dominio: su tipo de falla, la reincidencia y cuántos vinculados le quedan.
     */
    private void promover(ReporteBloqueado anulado, ReporteBloqueado promovido, List<ReporteBloqueado> vinculados,
                          Identidad identidad, Instant ahora) {
        List<ReporteBloqueado> otros = vinculados.stream().filter(v -> v.id() != promovido.id()).toList();
        Prioridad prioridad = ReglasPrioridad.calcular(promovido.tipoFalla(), anulado.reincidenciaDe() != null,
                otros.size());
        if (otros.stream().anyMatch(v -> v.tipoFalla().tieneRiesgoElectrico())) {
            prioridad = Prioridad.EMERGENCIA;
        }
        Instant venceEn = prioridad.venceEn(promovido.creadoEn());
        int version = reportes.convertirEnPrincipal(promovido.id(), anulado.luminariaId(), anulado.zonaId(), prioridad,
                venceEn, anulado.reincidenciaDe(), promovido.version());
        reportes.moverVinculados(anulado.id(), promovido.id());
        reportes.insertarHistorial(promovido.id(), null, EstadoReporte.RECIBIDO,
                "PROMOVIDO_POR_ANULACION_DE " + anulado.radicado().valor(), identidad, ahora);

        eventos.registrar("ReporteDesvinculado", promovido.id(), version, ahora, identidad,
                ApoyoReportes.payloadDesvinculado(promovido, anulado.id(), anulado.luminariaId(), anulado.zonaId(),
                        prioridad.name(), Fechas.iso(venceEn), anulado.reincidenciaDe()));
        if (anulado.luminariaCodigo() != null) {
            catalogo.bloquearLuminaria(anulado.luminariaCodigo()).ifPresent(l ->
                    eventos.registrar("LuminariaIdentificada", promovido.id(), version, ahora, identidad,
                            ApoyoReportes.payloadLuminariaIdentificada(promovido.id(), l)));
        }
        for (ReporteBloqueado otro : otros) {
            // moverVinculados subió la versión de cada uno en 1.
            eventos.registrar("ReporteVinculado", otro.id(), otro.version() + 1, ahora, identidad,
                    ApoyoReportes.payloadVinculado(otro.id(), otro.radicado().valor(), promovido.id(),
                            promovido.radicado().valor()));
        }
    }
}
