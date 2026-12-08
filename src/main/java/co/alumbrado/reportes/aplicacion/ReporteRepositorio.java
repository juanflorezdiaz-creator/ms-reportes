package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.dominio.Canal;
import co.alumbrado.reportes.dominio.CierreAnterior;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.MotivoAnulacion;
import co.alumbrado.reportes.dominio.PrincipalActivo;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.Radicado;
import co.alumbrado.reportes.dominio.TipoFalla;
import co.alumbrado.reportes.dominio.TipoReporte;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Reportes, contacto e historial en db-reportes. Los métodos que cambian un reporte reciben la versión que se leyó
 * al bloquearlo y devuelven la nueva: es la version_entidad de los eventos.
 */
public interface ReporteRepositorio {

    boolean existeRadicado(Radicado radicado);

    Optional<PrincipalActivo> principalActivoDe(long luminariaId);

    Optional<CierreAnterior> ultimoCierreDe(long luminariaId);

    long insertar(NuevoReporte reporte);

    /** Actualiza la prioridad si la versión no cambió; devuelve la nueva versión. */
    int actualizarPrioridad(long reporteId, Prioridad prioridad, Instant venceEn, int versionEsperada);

    void insertarContacto(long reporteId, String telefono, String correo, boolean aceptaAvisos, Instant aceptoEn);

    /** Si el actor viene de un evento, guarda también su event_id (evento_origen_id). */
    void insertarHistorial(long reporteId, EstadoReporte anterior, EstadoReporte nuevo, String motivo,
                           Identidad actor, Instant ocurridoEn);

    Optional<EstadoPublico> estadoPublico(Radicado radicado);

    // ---------- Cambios sobre un reporte existente (Actions 2 a 6 y eventos de ms-operaciones) ----------

    /** Busca el reporte y lo bloquea hasta el final de la transacción. */
    Optional<ReporteBloqueado> bloquear(Radicado radicado);

    Optional<ReporteBloqueado> bloquearPorId(long id);

    /** Vinculados de un principal, bloqueados, en orden de llegada. */
    List<ReporteBloqueado> bloquearVinculadosDe(long principalId);

    /** Cambia el estado de un principal, su orden activa y su novedad. */
    int cambiarEstado(long id, EstadoReporte nuevo, Long ordenId, String novedad, int versionEsperada);

    int cambiarNovedad(long id, String novedad, int versionEsperada);

    /** El principal pasa a ANULADO con su motivo. */
    int anular(long id, MotivoAnulacion motivo, int versionEsperada);

    /** Los vinculados no tienen estado propio: guardan el motivo y muestran el ANULADO de su principal. */
    void anularVinculados(long principalId, MotivoAnulacion motivo);

    /** El reporte pasa a VINCULADO: pierde estado y prioridad propios y toma la luminaria del principal. */
    int vincular(long id, long principalId, Long luminariaId, int versionEsperada);

    /** Un vinculado pasa a PRINCIPAL en RECIBIDO (Action 3 y promoción al anular). */
    int convertirEnPrincipal(long id, Long luminariaId, Integer zonaId, Prioridad prioridad, Instant venceEn,
                             Long reincidenciaDe, int versionEsperada);

    int identificarLuminaria(long id, long luminariaId, int zonaId, Long reincidenciaDe, int versionEsperada);

    /** Pasa los vinculados de un principal a otro (promoción al anular). */
    void moverVinculados(long deId, long aId);

    /** Ley 1581: el contacto del principal y de sus vinculados se borra 6 meses después del cierre. */
    void programarBorradoContacto(long principalId, Instant eliminarDespuesDe);

    record NuevoReporte(
            Radicado radicado,
            TipoReporte tipo,
            Long principalId,
            Long luminariaId,
            double lat,
            double lon,
            Integer zonaId,
            TipoFalla tipoFalla,
            String descripcion,
            Canal canal,
            Prioridad prioridad,
            Instant venceEn,
            EstadoReporte estado,
            Long reincidenciaDe,
            String claveFotoReferencia,
            String creadoPor,
            Instant creadoEn) {
    }

    /** Lo único que ve el ciudadano con su radicado (RF-05). Un vinculado muestra el estado de su principal. */
    record EstadoPublico(String radicado, EstadoReporte estado, Instant ultimoCambio, String novedad) {
    }

    /**
     * Reporte leído con bloqueo para cambiarlo. Estado y prioridad son nulos en un vinculado (solo el principal los
     * tiene); principalRadicado es nulo en un principal.
     */
    record ReporteBloqueado(
            long id,
            Radicado radicado,
            TipoReporte tipo,
            Long principalId,
            String principalRadicado,
            Long luminariaId,
            String luminariaCodigo,
            EstadoReporte estado,
            Prioridad prioridad,
            Instant venceEn,
            TipoFalla tipoFalla,
            Integer zonaId,
            double lat,
            double lon,
            Long reincidenciaDe,
            Long ordenId,
            String novedad,
            Instant creadoEn,
            int version) {

        public boolean esPrincipal() {
            return tipo == TipoReporte.PRINCIPAL;
        }

        public boolean esVinculado() {
            return tipo == TipoReporte.VINCULADO;
        }

        /** Para recalcular la prioridad con las reglas del dominio cuando le llega un vinculado. */
        public PrincipalActivo comoPrincipalActivo(int cantidadVinculados) {
            return new PrincipalActivo(id, radicado, estado, prioridad, tipoFalla, reincidenciaDe != null,
                    cantidadVinculados, creadoEn, version);
        }
    }
}
