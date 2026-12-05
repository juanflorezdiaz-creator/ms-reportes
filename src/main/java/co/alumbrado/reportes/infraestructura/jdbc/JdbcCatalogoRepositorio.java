package co.alumbrado.reportes.infraestructura.jdbc;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Catálogo en db-reportes. Las consultas geográficas usan PostGIS (GEOGRAPHY mide en metros). */
@Repository
public class JdbcCatalogoRepositorio implements CatalogoRepositorio {

    private static final String PUNTO = "ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)";

    private final JdbcClient jdbc;

    public JdbcCatalogoRepositorio(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LuminariaBloqueada> bloquearLuminaria(String codigo) {
        return jdbc.sql("""
                        SELECT l.id, l.codigo, p.codigo AS poste_codigo, p.zona_id,
                               ST_Y(p.ubicacion::geometry) AS lat, ST_X(p.ubicacion::geometry) AS lon
                        FROM luminaria l
                        JOIN poste p ON p.id = l.poste_id
                        WHERE l.codigo = :codigo AND l.activa
                        FOR UPDATE OF l
                        """)
                .param("codigo", codigo)
                .query((rs, n) -> new LuminariaBloqueada(rs.getLong("id"), rs.getString("codigo"),
                        rs.getString("poste_codigo"), rs.getDouble("lat"), rs.getDouble("lon"), rs.getInt("zona_id")))
                .optional();
    }

    @Override
    public Optional<Integer> zonaDelPunto(double lat, double lon) {
        return jdbc.sql("SELECT id FROM zona WHERE ST_Covers(geom, " + PUNTO + ") ORDER BY id LIMIT 1")
                .param("lat", lat)
                .param("lon", lon)
                .query(Integer.class)
                .optional();
    }

    @Override
    public List<LuminariaCercana> luminariasCercanas(double lat, double lon, int radioMetros) {
        return jdbc.sql("""
                        SELECT l.codigo AS luminaria_codigo, p.codigo AS poste_codigo,
                               ST_Y(p.ubicacion::geometry) AS lat, ST_X(p.ubicacion::geometry) AS lon,
                               ST_Distance(p.ubicacion, %1$s::geography) AS distancia_m,
                               r.radicado AS radicado_principal
                        FROM luminaria l
                        JOIN poste p ON p.id = l.poste_id
                        LEFT JOIN reporte r ON r.luminaria_id = l.id AND r.tipo = 'PRINCIPAL'
                                           AND r.estado IN ('RECIBIDO', 'PROGRAMADO', 'REPARADO')
                        WHERE l.activa AND ST_DWithin(p.ubicacion, %1$s::geography, :radio)
                        ORDER BY distancia_m, l.codigo
                        """.formatted(PUNTO))
                .param("lat", lat)
                .param("lon", lon)
                .param("radio", radioMetros)
                .query((rs, n) -> {
                    String radicado = rs.getString("radicado_principal");
                    return new LuminariaCercana(rs.getString("luminaria_codigo"), rs.getString("poste_codigo"),
                            rs.getDouble("lat"), rs.getDouble("lon"),
                            Math.round(rs.getDouble("distancia_m") * 10) / 10.0, radicado != null, radicado);
                })
                .list();
    }
}
