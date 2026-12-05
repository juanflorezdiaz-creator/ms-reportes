package co.alumbrado.reportes.infraestructura.jdbc;

import static co.alumbrado.reportes.infraestructura.jdbc.Sql.instante;
import static co.alumbrado.reportes.infraestructura.jdbc.Sql.ts;

import co.alumbrado.reportes.aplicacion.Identidad;
import co.alumbrado.reportes.aplicacion.ReporteRepositorio;
import co.alumbrado.reportes.dominio.CierreAnterior;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.PrincipalActivo;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.Radicado;
import co.alumbrado.reportes.dominio.TipoFalla;
import java.sql.Types;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reportes, contacto e historial en db-reportes (ver migración V1). */
@Repository
public class JdbcReporteRepositorio implements ReporteRepositorio {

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
                                                      actor_id, actor_rol, ocurrido_en)
                        VALUES (:reporte, :anterior, :nuevo, :motivo, :actor_id, :actor_rol, :ocurrido_en)
                        """)
                .param("reporte", reporteId)
                .param("anterior", anterior == null ? null : anterior.name(), Types.VARCHAR)
                .param("nuevo", nuevo.name())
                .param("motivo", motivo, Types.VARCHAR)
                .param("actor_id", actor.actorId())
                .param("actor_rol", actor.actorRol())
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
}
