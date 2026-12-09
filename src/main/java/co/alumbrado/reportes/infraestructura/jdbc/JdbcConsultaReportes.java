package co.alumbrado.reportes.infraestructura.jdbc;

import static co.alumbrado.reportes.infraestructura.jdbc.Sql.enumONulo;
import static co.alumbrado.reportes.infraestructura.jdbc.Sql.instante;

import co.alumbrado.reportes.aplicacion.ConsultaReportes;
import co.alumbrado.reportes.dominio.Canal;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.TipoFalla;
import co.alumbrado.reportes.dominio.TipoReporte;
import java.sql.Types;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Lecturas de la consola y del BFF sobre db-reportes. p es siempre el principal (el mismo reporte si es principal). */
@Repository
public class JdbcConsultaReportes implements ConsultaReportes {

    /** De mayor a menor prioridad. */
    private static final String ORDEN_PRIORIDAD =
            "CASE p.prioridad WHEN 'EMERGENCIA' THEN 0 WHEN 'ALTA' THEN 1 ELSE 2 END";

    private static final String DESDE_FILTRO = """
            FROM reporte r
            JOIN reporte p ON p.id = COALESCE(r.principal_id, r.id)
            LEFT JOIN luminaria l ON l.id = r.luminaria_id
            LEFT JOIN zona z ON z.id = r.zona_id
            WHERE (CAST(:zona AS text) IS NULL OR z.codigo = :zona)
              AND (CAST(:estado AS text) IS NULL OR p.estado = :estado)
              AND (CAST(:prioridad AS text) IS NULL OR p.prioridad = :prioridad)
              AND (CAST(:tipo AS text) IS NULL OR r.tipo = :tipo)
            """;

    private final JdbcClient jdbc;

    public JdbcConsultaReportes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ReporteResumen> filtrar(Filtro filtro, int limite, int desde) {
        return conFiltro(jdbc.sql("""
                        SELECT r.radicado, l.codigo AS luminaria_codigo, r.tipo, z.codigo AS zona,
                               p.estado, p.prioridad, p.vence_en
                        """ + DESDE_FILTRO + """
                        ORDER BY %s, p.vence_en NULLS LAST, r.creado_en, r.id
                        LIMIT :limite OFFSET :desde
                        """.formatted(ORDEN_PRIORIDAD)), filtro)
                .param("limite", limite)
                .param("desde", desde)
                .query((rs, n) -> new ReporteResumen(
                        rs.getString("radicado"),
                        rs.getString("luminaria_codigo"),
                        TipoReporte.valueOf(rs.getString("tipo")),
                        rs.getString("zona"),
                        enumONulo(rs, "estado", EstadoReporte.class),
                        enumONulo(rs, "prioridad", Prioridad.class),
                        instante(rs, "vence_en")))
                .list();
    }

    @Override
    public long contar(Filtro filtro) {
        return conFiltro(jdbc.sql("SELECT count(*) " + DESDE_FILTRO), filtro)
                .query(Long.class)
                .single();
    }

    @Override
    public List<ReporteSinLuminaria> sinLuminaria(int limite) {
        return jdbc.sql("""
                        SELECT p.radicado, ST_Y(p.ubicacion::geometry) AS lat, ST_X(p.ubicacion::geometry) AS lon,
                               p.descripcion, p.tipo_falla, p.prioridad, z.codigo AS zona, p.creado_en
                        FROM reporte p
                        LEFT JOIN zona z ON z.id = p.zona_id
                        WHERE p.tipo = 'PRINCIPAL' AND p.luminaria_id IS NULL AND p.estado = 'RECIBIDO'
                        ORDER BY %s, p.creado_en, p.id
                        LIMIT :limite
                        """.formatted(ORDEN_PRIORIDAD))
                .param("limite", limite)
                .query((rs, n) -> new ReporteSinLuminaria(
                        rs.getString("radicado"),
                        rs.getDouble("lat"),
                        rs.getDouble("lon"),
                        rs.getString("descripcion"),
                        TipoFalla.valueOf(rs.getString("tipo_falla")),
                        enumONulo(rs, "prioridad", Prioridad.class),
                        rs.getString("zona"),
                        instante(rs, "creado_en")))
                .list();
    }

    @Override
    public List<ReporteDetalle> detalle(Collection<String> radicados) {
        if (radicados.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT r.radicado, r.tipo, pr.radicado AS radicado_principal, p.estado, p.prioridad,
                               p.vence_en, r.tipo_falla, r.descripcion, r.canal, l.codigo AS luminaria_codigo,
                               po.codigo AS poste_codigo, po.direccion, po.barrio, z.codigo AS zona,
                               ST_Y(r.ubicacion::geometry) AS lat, ST_X(r.ubicacion::geometry) AS lon, p.novedad,
                               (SELECT count(*) FROM reporte v WHERE v.principal_id = r.id) AS cantidad_vinculados,
                               ri.radicado AS reincidencia_de,
                               r.clave_foto_referencia IS NOT NULL AS tiene_foto_referencia, r.creado_en
                        FROM reporte r
                        JOIN reporte p ON p.id = COALESCE(r.principal_id, r.id)
                        LEFT JOIN reporte pr ON pr.id = r.principal_id
                        LEFT JOIN luminaria l ON l.id = COALESCE(r.luminaria_id, p.luminaria_id)
                        LEFT JOIN poste po ON po.id = l.poste_id
                        LEFT JOIN zona z ON z.id = r.zona_id
                        LEFT JOIN reporte ri ON ri.id = p.reincidencia_de
                        WHERE r.radicado IN (:radicados)
                        """)
                .param("radicados", radicados)
                .query((rs, n) -> new ReporteDetalle(
                        rs.getString("radicado"),
                        TipoReporte.valueOf(rs.getString("tipo")),
                        rs.getString("radicado_principal"),
                        enumONulo(rs, "estado", EstadoReporte.class),
                        enumONulo(rs, "prioridad", Prioridad.class),
                        instante(rs, "vence_en"),
                        TipoFalla.valueOf(rs.getString("tipo_falla")),
                        rs.getString("descripcion"),
                        Canal.valueOf(rs.getString("canal")),
                        rs.getString("luminaria_codigo"),
                        rs.getString("poste_codigo"),
                        rs.getString("direccion"),
                        rs.getString("barrio"),
                        rs.getString("zona"),
                        rs.getDouble("lat"),
                        rs.getDouble("lon"),
                        rs.getString("novedad"),
                        rs.getInt("cantidad_vinculados"),
                        rs.getString("reincidencia_de"),
                        rs.getBoolean("tiene_foto_referencia"),
                        instante(rs, "creado_en")))
                .list();
    }

    private static JdbcClient.StatementSpec conFiltro(JdbcClient.StatementSpec sentencia, Filtro f) {
        return sentencia
                .param("zona", f.zona(), Types.VARCHAR)
                .param("estado", f.estado() == null ? null : f.estado().name(), Types.VARCHAR)
                .param("prioridad", f.prioridad() == null ? null : f.prioridad().name(), Types.VARCHAR)
                .param("tipo", f.tipo() == null ? null : f.tipo().name(), Types.VARCHAR);
    }
}
