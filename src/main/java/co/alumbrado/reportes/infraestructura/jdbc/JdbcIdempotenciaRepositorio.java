package co.alumbrado.reportes.infraestructura.jdbc;

import co.alumbrado.reportes.aplicacion.IdempotenciaRepositorio;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tabla idempotencia (migración V2). */
@Repository
public class JdbcIdempotenciaRepositorio implements IdempotenciaRepositorio {

    private final JdbcClient jdbc;

    public JdbcIdempotenciaRepositorio(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<RespuestaGuardada> buscar(UUID clave, String operacion) {
        return jdbc.sql("""
                        SELECT huella, codigo_http, respuesta::text AS respuesta
                        FROM idempotencia WHERE clave = :clave AND operacion = :operacion
                        """)
                .param("clave", clave)
                .param("operacion", operacion)
                .query((rs, n) -> new RespuestaGuardada(rs.getString("huella"), rs.getInt("codigo_http"),
                        rs.getString("respuesta")))
                .optional();
    }

    @Override
    public void guardar(UUID clave, String operacion, String huella, int codigoHttp, String cuerpo) {
        jdbc.sql("""
                        INSERT INTO idempotencia (clave, operacion, huella, codigo_http, respuesta)
                        VALUES (:clave, :operacion, :huella, :codigo, CAST(:respuesta AS jsonb))
                        """)
                .param("clave", clave)
                .param("operacion", operacion)
                .param("huella", huella)
                .param("codigo", codigoHttp)
                .param("respuesta", cuerpo)
                .update();
    }
}
