package co.alumbrado.reportes.infraestructura.jdbc;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Catálogo en db-reportes. Las consultas geográficas usan PostGIS (GEOGRAPHY mide en metros). */
@Repository
public class JdbcCatalogoRepositorio implements CatalogoRepositorio {

    private static final String PUNTO = "ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)";

    /**
     * Misma normalización que ReferenciaDireccion.normalizar: minúsculas, sin tildes, sin signos ni la palabra "no",
     * con un solo espacio. %s es la columna.
     */
    private static final String NORMALIZAR = """
            btrim(regexp_replace(regexp_replace(regexp_replace(
                translate(lower(coalesce(%s, '')), 'áéíóúüñ', 'aeiouun'),
                '[#.,°º-]+', ' ', 'g'), '\\mno\\M', ' ', 'g'), '\\s+', ' ', 'g'))""";

    /** Luminarias activas con su poste y el radicado del principal activo, si lo hay. %s es la condición. */
    private static final String POR_REFERENCIA = """
            SELECT l.codigo AS luminaria_codigo, p.codigo AS poste_codigo,
                   ST_Y(p.ubicacion::geometry) AS lat, ST_X(p.ubicacion::geometry) AS lon,
                   p.direccion, p.barrio, r.radicado AS radicado_principal
            FROM luminaria l
            JOIN poste p ON p.id = l.poste_id
            LEFT JOIN reporte r ON r.luminaria_id = l.id AND r.tipo = 'PRINCIPAL'
                               AND r.estado IN ('RECIBIDO', 'PROGRAMADO', 'REPARADO')
            WHERE l.activa AND (%s)
            ORDER BY p.codigo, l.codigo
            LIMIT :limite
            """;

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

    // ---------- Query 2 ----------

    @Override
    public List<LuminariaPorReferencia> buscarPorDireccion(String direccionNormalizada, int limite) {
        String condicion = NORMALIZAR.formatted("p.direccion") + " LIKE '%' || :texto || '%'";
        return jdbc.sql(POR_REFERENCIA.formatted(condicion))
                .param("texto", direccionNormalizada)
                .param("limite", limite)
                .query(JdbcCatalogoRepositorio::aReferencia)
                .list();
    }

    @Override
    public List<LuminariaPorReferencia> buscarPorBarrio(String barrioNormalizado, int limite) {
        String condicion = NORMALIZAR.formatted("p.barrio") + " LIKE '%' || :texto || '%'";
        return jdbc.sql(POR_REFERENCIA.formatted(condicion))
                .param("texto", barrioNormalizado)
                .param("limite", limite)
                .query(JdbcCatalogoRepositorio::aReferencia)
                .list();
    }

    @Override
    public List<LuminariaPorReferencia> buscarPorCruce(String prefijo1, String prefijo2, int limite) {
        String direccion = NORMALIZAR.formatted("p.direccion") + " || ' '";
        String condicion = direccion + " LIKE :p1 || '%' OR " + direccion + " LIKE :p2 || '%'";
        return jdbc.sql(POR_REFERENCIA.formatted(condicion))
                .param("p1", prefijo1)
                .param("p2", prefijo2)
                .param("limite", limite)
                .query(JdbcCatalogoRepositorio::aReferencia)
                .list();
    }

    // ---------- Zonas ----------

    @Override
    public List<Zona> zonas() {
        return jdbc.sql("SELECT id, codigo, nombre FROM zona ORDER BY codigo")
                .query((rs, n) -> new Zona(rs.getInt("id"), rs.getString("codigo"), rs.getString("nombre")))
                .list();
    }

    @Override
    public Optional<Integer> idDeZona(String codigo) {
        return jdbc.sql("SELECT id FROM zona WHERE codigo = :codigo")
                .param("codigo", codigo)
                .query(Integer.class)
                .optional();
    }

    // ---------- Action 17 ----------

    @Override
    public boolean guardarZona(String codigo, String nombre, String geometriaGeoJson) {
        return jdbc.sql("""
                        INSERT INTO zona (codigo, nombre, geom)
                        VALUES (:codigo, :nombre, ST_Multi(ST_SetSRID(ST_GeomFromGeoJSON(:geom), 4326)))
                        ON CONFLICT (codigo) DO UPDATE SET nombre = EXCLUDED.nombre, geom = EXCLUDED.geom
                        RETURNING (xmax = 0) AS creado
                        """)
                .param("codigo", codigo)
                .param("nombre", nombre)
                .param("geom", geometriaGeoJson)
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean geometriaValida(String geometriaGeoJson) {
        try {
            return jdbc.sql("""
                            SELECT GeometryType(g) IN ('POLYGON', 'MULTIPOLYGON') AND ST_IsValid(g)
                            FROM (SELECT ST_GeomFromGeoJSON(:geom) AS g) AS t
                            """)
                    .param("geom", geometriaGeoJson)
                    .query(Boolean.class)
                    .single();
        } catch (DataAccessException e) {
            // PostGIS no pudo leer el GeoJSON. La transacción queda abortada, pero la importación se rechaza entera.
            return false;
        }
    }

    @Override
    public Optional<String> zonaConNombre(String nombre, String salvoCodigo) {
        return jdbc.sql("SELECT codigo FROM zona WHERE nombre = :nombre AND codigo <> :codigo")
                .param("nombre", nombre)
                .param("codigo", salvoCodigo)
                .query(String.class)
                .optional();
    }

    @Override
    public PosteGuardado guardarPoste(String codigo, double lat, double lon, String direccion, String barrio,
                                      int zonaId) {
        return jdbc.sql("""
                        INSERT INTO poste (codigo, ubicacion, direccion, barrio, zona_id)
                        VALUES (:codigo, %s::geography, :direccion, :barrio, :zona)
                        ON CONFLICT (codigo) DO UPDATE SET ubicacion = EXCLUDED.ubicacion,
                            direccion = EXCLUDED.direccion, barrio = EXCLUDED.barrio, zona_id = EXCLUDED.zona_id
                        RETURNING id, (xmax = 0) AS creado
                        """.formatted(PUNTO))
                .param("codigo", codigo)
                .param("lat", lat)
                .param("lon", lon)
                .param("direccion", direccion, Types.VARCHAR)
                .param("barrio", barrio, Types.VARCHAR)
                .param("zona", zonaId)
                .query((rs, n) -> new PosteGuardado(rs.getLong("id"), rs.getBoolean("creado")))
                .single();
    }

    @Override
    public boolean guardarLuminaria(String codigo, long posteId, String tipo, boolean activa) {
        return jdbc.sql("""
                        INSERT INTO luminaria (poste_id, codigo, tipo, activa)
                        VALUES (:poste, :codigo, :tipo, :activa)
                        ON CONFLICT (codigo) DO UPDATE SET poste_id = EXCLUDED.poste_id, tipo = EXCLUDED.tipo,
                            activa = EXCLUDED.activa
                        RETURNING (xmax = 0) AS creado
                        """)
                .param("poste", posteId)
                .param("codigo", codigo)
                .param("tipo", tipo)
                .param("activa", activa)
                .query(Boolean.class)
                .single();
    }

    private static LuminariaPorReferencia aReferencia(ResultSet rs, int n) throws SQLException {
        return new LuminariaPorReferencia(rs.getString("luminaria_codigo"), rs.getString("poste_codigo"),
                rs.getDouble("lat"), rs.getDouble("lon"), rs.getString("direccion"), rs.getString("barrio"),
                rs.getString("radicado_principal"));
    }
}
