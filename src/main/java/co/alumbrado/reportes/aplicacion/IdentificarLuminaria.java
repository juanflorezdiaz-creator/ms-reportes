package co.alumbrado.reportes.aplicacion;

import static co.alumbrado.reportes.aplicacion.ApoyoReportes.estadoIncompatible;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio.LuminariaBloqueada;
import co.alumbrado.reportes.aplicacion.ReporteRepositorio.ReporteBloqueado;
import co.alumbrado.reportes.dominio.CambioPrioridad;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 4: el operador identifica la luminaria de un reporte que quedó sin ella ("no sé cuál es") y lo saca de su
 * bandeja (JS 2.2). Desde ese momento ms-operaciones lo puede asignar a una ruta.
 *
 * - Si la luminaria ya tiene un principal activo responde 409 con su radicado: el operador confirma con vincular,
 *   que guarda la luminaria y el vínculo juntos.
 * - Si la luminaria se cerró hace 30 días o menos, el reporte queda como reincidencia y su prioridad sube (regla 7).
 */
@Service
public class IdentificarLuminaria {

    private final ReporteRepositorio reportes;
    private final CatalogoRepositorio catalogo;
    private final RegistroEventos eventos;
    private final Clock reloj;

    public IdentificarLuminaria(ReporteRepositorio reportes, CatalogoRepositorio catalogo, RegistroEventos eventos,
                                Clock reloj) {
        this.reportes = reportes;
        this.catalogo = catalogo;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    public record Resultado(String radicado, String luminariaCodigo) {
    }

    @Transactional
    public Resultado ejecutar(String radicado, String luminariaCodigo, Identidad identidad) {
        identidad.exigirRol(Rol.OPERADOR, Rol.SUPERVISOR);
        String codigo = ApoyoReportes.vacioANulo(luminariaCodigo);
        if (codigo == null) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "Indique el código de la luminaria.",
                    "luminaria_codigo");
        }
        ReporteBloqueado reporte = ApoyoReportes.bloquear(reportes, radicado);
        if (reporte.esVinculado()) {
            throw ApoyoReportes.esVinculado(reporte);
        }
        LuminariaBloqueada luminaria = catalogo.bloquearLuminaria(codigo)
                .orElseThrow(() -> ErrorDeNegocio.noEncontrado("LUMINARIA_DESCONOCIDA",
                        "La luminaria no existe en el catálogo o no está activa: " + codigo));
        if (reporte.luminariaId() != null) {
            if (reporte.luminariaId() == luminaria.id()) {
                return new Resultado(reporte.radicado().valor(), luminaria.codigo());
            }
            throw ErrorDeNegocio.conflicto("LUMINARIA_YA_IDENTIFICADA",
                    "El reporte ya tiene otra luminaria identificada.", reporte.luminariaCodigo());
        }
        if (reporte.estado() != EstadoReporte.RECIBIDO) {
            throw estadoIncompatible("Solo se identifica la luminaria de un reporte en RECIBIDO.", reporte.estado());
        }
        Optional<PrincipalActivo> activo = reportes.principalActivoDe(luminaria.id());
        if (activo.isPresent()) {
            throw new LuminariaConPrincipalActivo(codigo, activo.get().radicado().valor());
        }

        Instant ahora = reloj.instant();
        Long reincidenciaDe = null;
        Optional<CierreAnterior> cierre = reportes.ultimoCierreDe(luminaria.id());
        if (cierre.isPresent() && ReglasRegistro.esReincidencia(cierre.get(), ahora)) {
            reincidenciaDe = cierre.get().reporteId();
        }
        int version = reportes.identificarLuminaria(reporte.id(), luminaria.id(), luminaria.zonaId(), reincidenciaDe,
                reporte.version());
        eventos.registrar("LuminariaIdentificada", reporte.id(), version, ahora, identidad,
                ApoyoReportes.payloadLuminariaIdentificada(reporte.id(), luminaria));

        if (reincidenciaDe != null) {
            Prioridad calculada = ReglasPrioridad.calcular(reporte.tipoFalla(), true, 0);
            if (calculada.esMasUrgenteQue(reporte.prioridad())) {
                Instant venceEn = calculada.venceEn(reporte.creadoEn());
                int nueva = reportes.actualizarPrioridad(reporte.id(), calculada, venceEn, version);
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("reporte_id", reporte.id());
                payload.put("prioridad", calculada.name());
                payload.put("motivo", CambioPrioridad.MOTIVO_REINCIDENCIA);
                payload.put("vence_en", Fechas.iso(venceEn));
                eventos.registrar("ReportePriorizado", reporte.id(), nueva, ahora, identidad, payload);
            }
        }
        return new Resultado(reporte.radicado().valor(), luminaria.codigo());
    }
}
