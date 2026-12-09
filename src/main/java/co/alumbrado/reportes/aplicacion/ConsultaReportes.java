package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.dominio.Canal;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.TipoFalla;
import co.alumbrado.reportes.dominio.TipoReporte;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Lecturas internas de la consola (Queries 4 y 5) y del BFF (detalle en lote). Un vinculado muestra el estado, la
 * prioridad y el vencimiento de su principal. Nunca incluyen datos de contacto (Ley 1581).
 */
public interface ConsultaReportes {

    List<ReporteResumen> filtrar(Filtro filtro, int limite, int desde);

    long contar(Filtro filtro);

    List<ReporteSinLuminaria> sinLuminaria(int limite);

    /** Detalle de los radicados que existen, en cualquier orden. */
    List<ReporteDetalle> detalle(Collection<String> radicados);

    /** Filtros opcionales: nulo es "cualquiera". zona es el código (por ejemplo C19). */
    record Filtro(String zona, EstadoReporte estado, Prioridad prioridad, TipoReporte tipo) {
    }

    record ReporteResumen(String radicado, String luminariaCodigo, TipoReporte tipo, String zona,
                          EstadoReporte estado, Prioridad prioridad, Instant venceEn) {
    }

    record ReporteSinLuminaria(String radicado, double lat, double lon, String referencias, TipoFalla tipoFalla,
                               Prioridad prioridad, String zona, Instant creadoEn) {
    }

    record ReporteDetalle(
            String radicado,
            TipoReporte tipo,
            String radicadoPrincipal,
            EstadoReporte estado,
            Prioridad prioridad,
            Instant venceEn,
            TipoFalla tipoFalla,
            String descripcion,
            Canal canal,
            String luminariaCodigo,
            String posteCodigo,
            String direccion,
            String barrio,
            String zona,
            double lat,
            double lon,
            String novedad,
            int cantidadVinculados,
            String reincidenciaDe,
            boolean tieneFotoReferencia,
            Instant creadoEn) {
    }
}
