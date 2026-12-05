package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.dominio.Canal;
import co.alumbrado.reportes.dominio.CierreAnterior;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.PrincipalActivo;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.Radicado;
import co.alumbrado.reportes.dominio.TipoFalla;
import co.alumbrado.reportes.dominio.TipoReporte;
import java.time.Instant;
import java.util.Optional;

/** Reportes, contacto e historial en db-reportes. */
public interface ReporteRepositorio {

    boolean existeRadicado(Radicado radicado);

    Optional<PrincipalActivo> principalActivoDe(long luminariaId);

    Optional<CierreAnterior> ultimoCierreDe(long luminariaId);

    long insertar(NuevoReporte reporte);

    /** Actualiza la prioridad si la versión no cambió; devuelve la nueva versión. */
    int actualizarPrioridad(long reporteId, Prioridad prioridad, Instant venceEn, int versionEsperada);

    void insertarContacto(long reporteId, String telefono, String correo, boolean aceptaAvisos, Instant aceptoEn);

    void insertarHistorial(long reporteId, EstadoReporte anterior, EstadoReporte nuevo, String motivo,
                           Identidad actor, Instant ocurridoEn);

    Optional<EstadoPublico> estadoPublico(Radicado radicado);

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
}
