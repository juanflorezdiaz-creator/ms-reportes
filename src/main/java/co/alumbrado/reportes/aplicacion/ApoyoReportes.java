package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio.LuminariaBloqueada;
import co.alumbrado.reportes.aplicacion.ReporteRepositorio.ReporteBloqueado;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.Radicado;
import java.util.LinkedHashMap;
import java.util.Map;

/** Piezas comunes de los casos de uso que cambian un reporte existente. */
final class ApoyoReportes {

    private ApoyoReportes() {
    }

    /** Un radicado mal formado responde igual que uno desconocido (404), como en la consulta pública. */
    static ReporteBloqueado bloquear(ReporteRepositorio reportes, String radicado) {
        if (!Radicado.esValido(radicado)) {
            throw desconocido(radicado);
        }
        return reportes.bloquear(new Radicado(radicado)).orElseThrow(() -> desconocido(radicado));
    }

    static ErrorDeNegocio desconocido(String radicado) {
        return ErrorDeNegocio.noEncontrado("RADICADO_DESCONOCIDO", "No encontramos un reporte con ese radicado: " + radicado);
    }

    static ErrorDeNegocio estadoIncompatible(String mensaje, EstadoReporte actual) {
        return ErrorDeNegocio.conflicto("ESTADO_INCOMPATIBLE", mensaje, "estado actual: " + actual);
    }

    /** Las operaciones sobre la falla se hacen en el principal; el vinculado solo lo apunta. */
    static ErrorDeNegocio esVinculado(ReporteBloqueado r) {
        return ErrorDeNegocio.conflicto("TIPO_INCOMPATIBLE",
                "El reporte está vinculado a otro; haga la operación sobre su principal.", r.principalRadicado());
    }

    static String vacioANulo(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static Map<String, Object> punto(double lat, double lon) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("lat", lat);
        m.put("lon", lon);
        return m;
    }

    /** Payload de LuminariaIdentificada (catálogo de eventos): ms-operaciones completa su proyección con él. */
    static Map<String, Object> payloadLuminariaIdentificada(long reporteId, LuminariaBloqueada l) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("reporte_id", reporteId);
        p.put("luminaria_id", l.id());
        p.put("luminaria_codigo", l.codigo());
        p.put("poste_codigo", l.posteCodigo());
        p.put("poste_ubicacion", punto(l.posteLat(), l.posteLon()));
        p.put("zona_id", l.zonaId());
        return p;
    }

    /**
     * Payload de ReporteDesvinculado. Además de lo que pide el catálogo (reporte_id, principal_anterior_id, ubicacion,
     * zona_id, prioridad) lleva radicado y vence_en: ms-operaciones los necesita para agregarlo a su proyección.
     */
    static Map<String, Object> payloadDesvinculado(ReporteBloqueado r, long principalAnteriorId, Long luminariaId,
                                                   Integer zonaId, String prioridad, String venceEn,
                                                   Long reincidenciaDe) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("reporte_id", r.id());
        p.put("radicado", r.radicado().valor());
        p.put("principal_anterior_id", principalAnteriorId);
        p.put("luminaria_id", luminariaId);
        p.put("ubicacion", punto(r.lat(), r.lon()));
        p.put("zona_id", zonaId);
        p.put("tipo_falla", r.tipoFalla().name());
        p.put("prioridad", prioridad);
        p.put("vence_en", venceEn);
        p.put("reincidencia_de", reincidenciaDe);
        return p;
    }

    static Map<String, Object> payloadVinculado(long reporteId, String radicado, long principalId,
                                                String principalRadicado) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("reporte_id", reporteId);
        p.put("radicado", radicado);
        p.put("principal_id", principalId);
        p.put("principal_radicado", principalRadicado);
        return p;
    }
}
