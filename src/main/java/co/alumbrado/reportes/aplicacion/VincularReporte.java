package co.alumbrado.reportes.aplicacion;

import static co.alumbrado.reportes.aplicacion.ApoyoReportes.estadoIncompatible;

import co.alumbrado.reportes.aplicacion.ReporteRepositorio.ReporteBloqueado;
import co.alumbrado.reportes.dominio.CambioPrioridad;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.ReglasPrioridad;
import co.alumbrado.reportes.dominio.Rol;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 2: el operador confirma que dos reportes son la misma falla (JS 2.2, regla 1). El reporte conserva su
 * radicado, pierde estado y prioridad propios y muestra los de su principal. Se recalcula la prioridad del principal.
 *
 * Solo se vincula un principal en RECIBIDO y sin vinculados propios: uno PROGRAMADO ya tiene orden y uno con vinculados
 * es otra falla confirmada por varias personas. Si los dos tienen luminaria, debe ser la misma. Si solo el reporte la
 * tiene, se pide vincular al revés (el que no la tiene al que sí), para no perder la luminaria identificada.
 */
@Service
public class VincularReporte {

    private final ReporteRepositorio reportes;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public VincularReporte(ReporteRepositorio reportes, RegistroEventos eventos, Clock reloj) {
        this.reportes = reportes;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    public record Resultado(String radicado, String radicadoPrincipal) {
    }

    @Transactional
    public Resultado ejecutar(String radicado, String radicadoPrincipal, Identidad identidad) {
        identidad.exigirRol(Rol.OPERADOR, Rol.SUPERVISOR);
        if (radicadoPrincipal == null || radicadoPrincipal.isBlank()) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "Indique el radicado del principal.",
                    "radicado_principal");
        }
        if (radicado.equals(radicadoPrincipal)) {
            throw ErrorDeNegocio.datosInvalidos("VINCULO_CONSIGO_MISMO", "Un reporte no se puede vincular consigo mismo.",
                    radicado);
        }
        // Se bloquean siempre en el mismo orden para que dos operadores no se esperen entre sí (deadlock).
        ReporteBloqueado reporte;
        ReporteBloqueado principal;
        if (radicado.compareTo(radicadoPrincipal) < 0) {
            reporte = ApoyoReportes.bloquear(reportes, radicado);
            principal = ApoyoReportes.bloquear(reportes, radicadoPrincipal);
        } else {
            principal = ApoyoReportes.bloquear(reportes, radicadoPrincipal);
            reporte = ApoyoReportes.bloquear(reportes, radicado);
        }

        if (principal.esVinculado()) {
            throw ErrorDeNegocio.conflicto("NO_ES_PRINCIPAL",
                    "El destino está vinculado a otro reporte; vincule al principal.", principal.principalRadicado());
        }
        if (!principal.estado().esActivo()) {
            throw estadoIncompatible("El principal ya no está activo.", principal.estado());
        }
        if (reporte.esVinculado()) {
            if (Objects.equals(reporte.principalId(), principal.id())) {
                return new Resultado(reporte.radicado().valor(), principal.radicado().valor());
            }
            throw ErrorDeNegocio.conflicto("YA_VINCULADO",
                    "El reporte ya está vinculado a otro principal; sepárelo primero.", reporte.principalRadicado());
        }
        if (reporte.estado() != EstadoReporte.RECIBIDO) {
            throw estadoIncompatible("Solo se vincula un reporte en RECIBIDO.", reporte.estado());
        }
        if (!reportes.bloquearVinculadosDe(reporte.id()).isEmpty()) {
            throw ErrorDeNegocio.conflicto("TIENE_VINCULADOS",
                    "El reporte tiene sus propios vinculados; vincule los reportes al revés.", reporte.radicado().valor());
        }
        if (reporte.luminariaId() != null) {
            if (principal.luminariaId() == null) {
                throw ErrorDeNegocio.conflicto("PRINCIPAL_SIN_LUMINARIA",
                        "El principal no tiene luminaria identificada; vincúlelo a este reporte, que sí la tiene.",
                        reporte.radicado().valor());
            }
            if (!reporte.luminariaId().equals(principal.luminariaId())) {
                throw ErrorDeNegocio.conflicto("LUMINARIA_DISTINTA",
                        "Los reportes son de luminarias distintas: son dos fallas.",
                        reporte.luminariaCodigo() + " / " + principal.luminariaCodigo());
            }
        }

        Instant ahora = reloj.instant();
        int vinculadosAntes = reportes.bloquearVinculadosDe(principal.id()).size();
        int version = reportes.vincular(reporte.id(), principal.id(), principal.luminariaId(), reporte.version());
        reportes.insertarHistorial(reporte.id(), EstadoReporte.RECIBIDO, principal.estado(),
                "VINCULADO_A " + principal.radicado().valor(), identidad, ahora);
        eventos.registrar("ReporteVinculado", reporte.id(), version, ahora, identidad,
                ApoyoReportes.payloadVinculado(reporte.id(), reporte.radicado().valor(), principal.id(),
                        principal.radicado().valor()));

        Optional<CambioPrioridad> cambio = ReglasPrioridad.alVincular(
                principal.comoPrincipalActivo(vinculadosAntes), reporte.tipoFalla());
        if (cambio.isPresent()) {
            CambioPrioridad c = cambio.get();
            int versionPrincipal = reportes.actualizarPrioridad(principal.id(), c.nueva(), c.venceEn(),
                    principal.version());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("reporte_id", principal.id());
            payload.put("prioridad", c.nueva().name());
            payload.put("motivo", c.motivo());
            payload.put("vence_en", Fechas.iso(c.venceEn()));
            eventos.registrar("ReportePriorizado", principal.id(), versionPrincipal, ahora, identidad, payload);
        }
        return new Resultado(reporte.radicado().valor(), principal.radicado().valor());
    }
}
