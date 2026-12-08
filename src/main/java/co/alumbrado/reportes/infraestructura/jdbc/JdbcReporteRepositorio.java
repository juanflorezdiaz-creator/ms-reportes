package co.alumbrado.reportes.infraestructura.jdbc;

import static co.alumbrado.reportes.infraestructura.jdbc.Sql.enteroONulo;
import static co.alumbrado.reportes.infraestructura.jdbc.Sql.enumONulo;
import static co.alumbrado.reportes.infraestructura.jdbc.Sql.instante;
import static co.alumbrado.reportes.infraestructura.jdbc.Sql.largoONulo;
import static co.alumbrado.reportes.infraestructura.jdbc.Sql.ts;

import co.alumbrado.reportes.aplicacion.Identidad;
import co.alumbrado.reportes.aplicacion.ReporteRepositorio;
import co.alumbrado.reportes.dominio.CierreAnterior;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.MotivoAnulacion;
import co.alumbrado.reportes.dominio.PrincipalActivo;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.Radicado;
import co.alumbrado.reportes.dominio.TipoFalla;
import co.alumbrado.reportes.dominio.TipoReporte;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reportes, contacto e historial en db-reportes (ver migración V1). */
@Repository
public class JdbcReporteRepositorio implements ReporteRepositorio {

    private static final Pattern UUID_VALIDO =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    /** Columnas de ReporteBloqueado. El bloqueo es solo de la fila del reporte (FOR UPDATE OF r). */
    private static final String SELECT_BLOQUEADO = """
            SELECT r.id, r.radicado, r.tipo, r.principal_id, p.radicado AS principal_radicado,
                   r.luminaria_id, l.codigo AS luminaria_codigo, r.estado, r.prioridad, r.vence_en, r.tipo_falla,
                   r.zona_id, ST_Y(r.ubicacion::geometry) AS lat, ST_X(r.ubicacion::geometry) AS lon,
                   r.reincidencia_de, r.orden_id, r.novedad, r.creado_en, r.version
            FROM reporte r
            LEFT JOIN reporte p ON p.id = r.principal_id
            LEFT JOIN luminaria l ON l.id = r.luminaria_id
            """;

    private final JdbcClient jdbc;

    public JdbcReporteRepositorio(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existeRadicado(Radicado radicado) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM reporte WHERE radicado = :radicado)")
                .param("radicado", radicado.valor())
                .query(Boolean.class)
                .single();
    }

    @Override
    public Optional<PrincipalActivo> principalActivoDe(long luminariaId) {
        return jdbc.sql("""
                        SELECT r.id, r.radicado, r.estado, r.prioridad, r.tipo_falla, r.creado_en, r.version,
                               r.reincidencia_de IS NOT NULL AS es_reincidencia,
                               (SELECT count(*) FROM reporte v WHERE v.principal_id = r.id) AS vinculados
                        FROM reporte r
                        WHERE r.luminaria_id = :luminaria AND r.tipo = 'PRINCIPAL'
                          AND r.estado IN ('RECIBIDO', 'PROGRAMADO', 'REPARADO')
                        """)
                .param("luminaria", luminariaId)
                .query((rs, n) -> new PrincipalActivo(
                        rs.getLong("id"),
                        new Radicado(rs.getString("radicado")),
                        EstadoReporte.valueOf(rs.getString("estado")),
                        Prioridad.valueOf(rs.getString("prioridad")),
                        TipoFalla.valueOf(rs.getString("tipo_falla")),
                        rs.getBoolean("es_reincidencia"),
                        rs.getInt("vinculados"),
                        instante(rs, "creado_en"),
                        rs.getInt("version")))
                .optional();
    }

    @Override
    public Optional<CierreAnterior> ultimoCierreDe(long luminariaId) {
        return jdbc.sql("""
                        SELECT r.id, h.ocurrido_en
                        FROM reporte r
                        JOIN historial_estado h ON h.reporte_id = r.id AND h.estado_nuevo = 'CERRADO'
                        WHERE r.luminaria_id = :luminaria AND r.tipo = 'PRINCIPAL'
                        ORDER BY h.ocurrido_en DESC
                        LIMIT 1
                        """)
                .param("luminaria", luminariaId)
                .query((rs, n) -> new CierreAnterior(rs.getLong("id"), instante(rs, "ocurrido_en")))
                .optional();
    }

    @Override
    public long insertar(NuevoReporte r) {
        return jdbc.sql("""
                        INSERT INTO reporte (radicado, tipo, principal_id, luminaria_id, ubicacion, zona_id,
                                             tipo_falla, descripcion, canal, prioridad, vence_en, estado,
                                             reincidencia_de, clave_foto_referencia, creado_por, creado_en)
                        VALUES (:radicado, :tipo, :principal, :luminaria,
                                ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography, :zona,
                                :tipo_falla, :descripcion, :canal, :prioridad, :vence_en, :estado,
                                :reincidencia_de, :clave_foto, :creado_por, :creado_en)
                        RETURNING id
                        """)
                .param("radicado", r.radicado().valor())
                .param("tipo", r.tipo().name())
                .param("principal", r.principalId(), Types.BIGINT)
                .param("luminaria", r.luminariaId(), Types.BIGINT)
                .param("lat", r.lat())
                .param("lon", r.lon())
                .param("zona", r.zonaId(), Types.INTEGER)
                .param("tipo_falla", r.tipoFalla().name())
                .param("descripcion", r.descripcion(), Types.VARCHAR)
                .param("canal", r.canal().name())
                .param("prioridad", r.prioridad() == null ? null : r.prioridad().name(), Types.VARCHAR)
                .param("vence_en", ts(r.venceEn()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("estado", r.estado() == null ? null : r.estado().name(), Types.VARCHAR)
                .param("reincidencia_de", r.reincidenciaDe(), Types.BIGINT)
                .param("clave_foto", r.claveFotoReferencia(), Types.VARCHAR)
                .param("creado_por", r.creadoPor(), Types.VARCHAR)
                .param("creado_en", ts(r.creadoEn()), Types.TIMESTAMP_WITH_TIMEZONE)
                .query(Long.class)
                .single();
    }

    @Override
    public int actualizarPrioridad(long reporteId, Prioridad prioridad, Instant venceEn, int versionEsperada) {
        return jdbc.sql("""
                        UPDATE reporte SET prioridad = :prioridad, vence_en = :vence_en, version = version + 1
                        WHERE id = :id AND version = :version
                        RETURNING version
                        """)
                .param("prioridad", prioridad.name())
                .param("vence_en", ts(venceEn), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("id", reporteId)
                .param("version", versionEsperada)
                .query(Integer.class)
                .optional()
                .orElseThrow(() -> ErrorDeNegocio.conflicto("CONFLICTO_CONCURRENTE",
                        "El reporte principal cambió mientras se registraba. Intente de nuevo.", null));
    }

    @Override
    public void insertarContacto(long reporteId, String telefono, String correo, boolean aceptaAvisos,
                                 Instant aceptoEn) {
        jdbc.sql("""
                        INSERT INTO contacto_reportante (reporte_id, telefono, correo, acepta_avisos, acepto_tratamiento_en)
                        VALUES (:reporte, :telefono, :correo, :acepta_avisos, :acepto_en)
                        """)
                .param("reporte", reporteId)
                .param("telefono", telefono, Types.VARCHAR)
                .param("correo", correo, Types.VARCHAR)
                .param("acepta_avisos", aceptaAvisos)
                .param("acepto_en", ts(aceptoEn), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    public void insertarHistorial(long reporteId, EstadoReporte anterior, EstadoReporte nuevo, String motivo,
                                  Identidad actor, Instant ocurridoEn) {
        jdbc.sql("""
                        INSERT INTO historial_estado (reporte_id, estado_anterior, estado_nuevo, motivo,
                                                      actor_id, actor_rol, evento_origen_id, ocurrido_en)
                        VALUES (:reporte, :anterior, :nuevo, :motivo, :actor_id, :actor_rol,
                                CAST(:evento AS uuid), :ocurrido_en)
                        """)
                .param("reporte", reporteId)
                .param("anterior", anterior == null ? null : anterior.name(), Types.VARCHAR)
                .param("nuevo", nuevo.name())
                .param("motivo", motivo, Types.VARCHAR)
                .param("actor_id", actor.actorId())
                .param("actor_rol", actor.actorRol())
                .param("evento", eventoOrigen(actor), Types.VARCHAR)
                .param("ocurrido_en", ts(ocurridoEn), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    public Optional<EstadoPublico> estadoPublico(Radicado radicado) {
        // Un vinculado no tiene estado propio: muestra el de su principal.
        return jdbc.sql("""
                        SELECT r.radicado, p.estado, p.novedad,
                               GREATEST(r.creado_en,
                                        COALESCE((SELECT max(h.ocurrido_en) FROM historial_estado h
                                                  WHERE h.reporte_id = p.id), p.creado_en)) AS ultimo_cambio
                        FROM reporte r
                        JOIN reporte p ON p.id = COALESCE(r.principal_id, r.id)
                        WHERE r.radicado = :radicado
                        """)
                .param("radicado", radicado.valor())
                .query((rs, n) -> new EstadoPublico(rs.getString("radicado"),
                        EstadoReporte.valueOf(rs.getString("estado")), instante(rs, "ultimo_cambio"),
                        rs.getString("novedad")))
                .optional();
    }

    // ---------- Cambios sobre un reporte existente ----------

    @Override
    public Optional<ReporteBloqueado> bloquear(Radicado radicado) {
        return jdbc.sql(SELECT_BLOQUEADO + "WHERE r.radicado = :radicado FOR UPDATE OF r")
                .param("radicado", radicado.valor())
                .query(JdbcReporteRepositorio::aBloqueado)
                .optional();
    }

    @Override
    public Optional<ReporteBloqueado> bloquearPorId(long id) {
        return jdbc.sql(SELECT_BLOQUEADO + "WHERE r.id = :id FOR UPDATE OF r")
                .param("id", id)
                .query(JdbcReporteRepositorio::aBloqueado)
                .optional();
    }

    @Override
    public List<ReporteBloqueado> bloquearVinculadosDe(long principalId) {
        return jdbc.sql(SELECT_BLOQUEADO + "WHERE r.principal_id = :principal ORDER BY r.creado_en, r.id FOR UPDATE OF r")
                .param("principal", principalId)
                .query(JdbcReporteRepositorio::aBloqueado)
                .list();
    }

    @Override
    public int cambiarEstado(long id, EstadoReporte nuevo, Long ordenId, String novedad, int versionEsperada) {
        return conVersion(jdbc.sql("""
                        UPDATE reporte SET estado = :estado, orden_id = :orden, novedad = :novedad, version = version + 1
                        WHERE id = :id AND version = :version AND tipo = 'PRINCIPAL'
                        RETURNING version
                        """)
                .param("estado", nuevo.name())
                .param("orden", ordenId, Types.BIGINT)
                .param("novedad", novedad, Types.VARCHAR)
                .param("id", id)
                .param("version", versionEsperada));
    }

    @Override
    public int cambiarNovedad(long id, String novedad, int versionEsperada) {
        return conVersion(jdbc.sql("""
                        UPDATE reporte SET novedad = :novedad, version = version + 1
                        WHERE id = :id AND version = :version
                        RETURNING version
                        """)
                .param("novedad", novedad, Types.VARCHAR)
                .param("id", id)
                .param("version", versionEsperada));
    }

    @Override
    public int anular(long id, MotivoAnulacion motivo, int versionEsperada) {
        return conVersion(jdbc.sql("""
                        UPDATE reporte SET estado = 'ANULADO', motivo_anulacion = :motivo, novedad = NULL,
                                           version = version + 1
                        WHERE id = :id AND version = :version AND tipo = 'PRINCIPAL'
                        RETURNING version
                        """)
                .param("motivo", motivo.name())
                .param("id", id)
                .param("version", versionEsperada));
    }

    @Override
    public void anularVinculados(long principalId, MotivoAnulacion motivo) {
        jdbc.sql("""
                        UPDATE reporte SET motivo_anulacion = :motivo, version = version + 1
                        WHERE principal_id = :principal
                        """)
                .param("motivo", motivo.name())
                .param("principal", principalId)
                .update();
    }

    @Override
    public int vincular(long id, long principalId, Long luminariaId, int versionEsperada) {
        return conVersion(jdbc.sql("""
                        UPDATE reporte SET tipo = 'VINCULADO', principal_id = :principal, luminaria_id = :luminaria,
                                           estado = NULL, prioridad = NULL, vence_en = NULL, novedad = NULL,
                                           orden_id = NULL, version = version + 1
                        WHERE id = :id AND version = :version
                        RETURNING version
                        """)
                .param("principal", principalId)
                .param("luminaria", luminariaId, Types.BIGINT)
                .param("id", id)
                .param("version", versionEsperada));
    }

    @Override
    public int convertirEnPrincipal(long id, Long luminariaId, Integer zonaId, Prioridad prioridad, Instant venceEn,
                                    Long reincidenciaDe, int versionEsperada) {
        return conVersion(jdbc.sql("""
                        UPDATE reporte SET tipo = 'PRINCIPAL', principal_id = NULL, luminaria_id = :luminaria,
                                           zona_id = COALESCE(:zona, zona_id), estado = 'RECIBIDO',
                                           prioridad = :prioridad, vence_en = :vence_en,
                                           reincidencia_de = :reincidencia_de, motivo_anulacion = NULL,
                                           novedad = NULL, orden_id = NULL, version = version + 1
                        WHERE id = :id AND version = :version
                        RETURNING version
                        """)
                .param("luminaria", luminariaId, Types.BIGINT)
                .param("zona", zonaId, Types.INTEGER)
                .param("prioridad", prioridad.name())
                .param("vence_en", ts(venceEn), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("reincidencia_de", reincidenciaDe, Types.BIGINT)
                .param("id", id)
                .param("version", versionEsperada));
    }

    @Override
    public int identificarLuminaria(long id, long luminariaId, int zonaId, Long reincidenciaDe, int versionEsperada) {
        return conVersion(jdbc.sql("""
                        UPDATE reporte SET luminaria_id = :luminaria, zona_id = :zona,
                                           reincidencia_de = COALESCE(:reincidencia_de, reincidencia_de),
                                           version = version + 1
                        WHERE id = :id AND version = :version AND tipo = 'PRINCIPAL'
                        RETURNING version
                        """)
                .param("luminaria", luminariaId)
                .param("zona", zonaId)
                .param("reincidencia_de", reincidenciaDe, Types.BIGINT)
                .param("id", id)
                .param("version", versionEsperada));
    }

    @Override
    public void moverVinculados(long deId, long aId) {
        jdbc.sql("""
                        UPDATE reporte SET principal_id = :a, version = version + 1
                        WHERE principal_id = :de AND id <> :a
                        """)
                .param("a", aId)
                .param("de", deId)
                .update();
    }

    @Override
    public void programarBorradoContacto(long principalId, Instant eliminarDespuesDe) {
        jdbc.sql("""
                        UPDATE contacto_reportante SET eliminar_despues_de = :cuando
                        WHERE reporte_id IN (SELECT id FROM reporte WHERE id = :principal OR principal_id = :principal)
                        """)
                .param("cuando", ts(eliminarDespuesDe), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("principal", principalId)
                .update();
    }

    // ---------- Ayudas ----------

    /** El reporte se bloqueó antes de cambiarlo, así que una versión distinta indica un error de programación. */
    private static int conVersion(JdbcClient.StatementSpec sentencia) {
        return sentencia.query(Integer.class)
                .optional()
                .orElseThrow(() -> ErrorDeNegocio.conflicto("CONFLICTO_CONCURRENTE",
                        "El reporte cambió mientras se actualizaba. Intente de nuevo.", null));
    }

    private static String eventoOrigen(Identidad actor) {
        String causa = actor.causationId();
        return causa != null && UUID_VALIDO.matcher(causa).matches() ? causa : null;
    }

    private static ReporteBloqueado aBloqueado(ResultSet rs, int n) throws SQLException {
        String principalRadicado = rs.getString("principal_radicado");
        return new ReporteBloqueado(
                rs.getLong("id"),
                new Radicado(rs.getString("radicado")),
                TipoReporte.valueOf(rs.getString("tipo")),
                largoONulo(rs, "principal_id"),
                principalRadicado,
                largoONulo(rs, "luminaria_id"),
                rs.getString("luminaria_codigo"),
                enumONulo(rs, "estado", EstadoReporte.class),
                enumONulo(rs, "prioridad", Prioridad.class),
                instante(rs, "vence_en"),
                TipoFalla.valueOf(rs.getString("tipo_falla")),
                enteroONulo(rs, "zona_id"),
                rs.getDouble("lat"),
                rs.getDouble("lon"),
                largoONulo(rs, "reincidencia_de"),
                largoONulo(rs, "orden_id"),
                rs.getString("novedad"),
                instante(rs, "creado_en"),
                rs.getInt("version"));
    }
}
