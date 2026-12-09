package co.alumbrado.reportes.aplicacion;

import static co.alumbrado.reportes.aplicacion.ApoyoReportes.estadoIncompatible;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio.LuminariaBloqueada;
import co.alumbrado.reportes.aplicacion.ReporteRepositorio.ReporteBloqueado;
import co.alumbrado.reportes.dominio.CierreAnterior;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.LuminariaConPrincipalActivo;
import co.alumbrado.reportes.dominio.PrincipalActivo;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.ReglasPrioridad;
import co.alumbrado.reportes.dominio.ReglasRegistro;
import co.alumbrado.reportes.dominio.Rol;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 3: separar un reporte que se vinculó por error (JS 2.2, regla 1). Queda como principal en RECIBIDO con su
 * propio radicado y la luminaria pendiente de identificar, o con la luminaria correcta si el operador la indica. Su
 * prioridad se calcula como la de un principal nuevo; el reloj corre desde que la persona hizo el reporte.
 */
@Service
public class DesvincularReporte {

    private final ReporteRepositorio reportes;
    private final CatalogoRepositorio catalogo;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public DesvincularReporte(ReporteRepositorio reportes, CatalogoRepositorio catalogo, RegistroEventos eventos,
                              Clock reloj) {
        this.reportes = reportes;
        this.catalogo = catalogo;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    public record Resultado(String radicado, EstadoReporte estado) {
    }

    @Transactional
    public Resultado ejecutar(String radicado, String luminariaCodigo, Identidad identidad) {
        identidad.exigirRol(Rol.OPERADOR, Rol.SUPERVISOR);
        ReporteBloqueado reporte = ApoyoReportes.bloquear(reportes, radicado);
        if (!reporte.esVinculado()) {
            throw ErrorDeNegocio.conflicto("NO_VINCULADO", "El reporte no está vinculado a otro.", radicado);
        }
        ReporteBloqueado principal = reportes.bloquearPorId(reporte.principalId())
                .orElseThrow(() -> new IllegalStateException("Vinculado sin principal: " + radicado));
        if (!principal.estado().esActivo()) {
            throw estadoIncompatible("El principal ya terminó; el reporte se queda con él.", principal.estado());
        }

        Instant ahora = reloj.instant();
        LuminariaBloqueada luminaria = null;
        Long reincidenciaDe = null;
        Integer zonaId = reporte.zonaId();
        String codigo = ApoyoReportes.vacioANulo(luminariaCodigo);
        if (codigo != null) {
            luminaria = catalogo.bloquearLuminaria(codigo)
                    .orElseThrow(() -> ErrorDeNegocio.noEncontrado("LUMINARIA_DESCONOCIDA",
                            "La luminaria no existe en el catálogo o no está activa: " + codigo));
            Optional<PrincipalActivo> activo = reportes.principalActivoDe(luminaria.id());
            if (activo.isPresent()) {
                throw new LuminariaConPrincipalActivo(codigo, activo.get().radicado().valor());
            }
            Optional<CierreAnterior> cierre = reportes.ultimoCierreDe(luminaria.id());
            if (cierre.isPresent() && ReglasRegistro.esReincidencia(cierre.get(), ahora)) {
                reincidenciaDe = cierre.get().reporteId();
            }
            zonaId = luminaria.zonaId();
        }

        Prioridad prioridad = ReglasPrioridad.calcular(reporte.tipoFalla(), reincidenciaDe != null, 0);
        Instant venceEn = prioridad.venceEn(reporte.creadoEn());
        int version = reportes.convertirEnPrincipal(reporte.id(), luminaria == null ? null : luminaria.id(), zonaId,
                prioridad, venceEn, reincidenciaDe, reporte.version());
        reportes.insertarHistorial(reporte.id(), null, EstadoReporte.RECIBIDO,
                "DESVINCULADO_DE " + principal.radicado().valor(), identidad, ahora);
        eventos.registrar("ReporteDesvinculado", reporte.id(), version, ahora, identidad,
                ApoyoReportes.payloadDesvinculado(reporte, principal.id(), luminaria == null ? null : luminaria.id(),
                        zonaId, prioridad.name(), Fechas.iso(venceEn), reincidenciaDe));
        if (luminaria != null) {
            // ms-operaciones agrega el reporte con ReporteDesvinculado y lo completa con el poste: queda asignable.
            eventos.registrar("LuminariaIdentificada", reporte.id(), version, ahora, identidad,
                    ApoyoReportes.payloadLuminariaIdentificada(reporte.id(), luminaria));
        }
        return new Resultado(reporte.radicado().valor(), EstadoReporte.RECIBIDO);
    }
}
