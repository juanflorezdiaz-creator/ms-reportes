package co.alumbrado.reportes.dominio;

import java.util.Optional;

/**
 * Por qué un reporte de una ruta no se pudo programar (saga 1, evento ProgramacionRechazada). ms-operaciones
 * cancela la orden con cualquiera de ellos.
 */
public enum MotivoRechazoProgramacion {
    /** El reporte ya tiene otra orden: otro supervisor lo asignó primero. */
    YA_PROGRAMADO,
    /** El reporte se anuló mientras tanto. */
    ANULADO,
    /** El reporte ya está cerrado. */
    CERRADO,
    /** El reporte se vinculó a otro principal: la orden es del principal. */
    VINCULADO,
    /** El reporte todavía no tiene la luminaria identificada: la cuadrilla no sabría a qué poste ir. */
    SIN_LUMINARIA,
    /** ms-reportes no conoce el reporte. */
    REPORTE_DESCONOCIDO;

    /**
     * Regla de la saga 1, paso T2: solo se programa un principal en RECIBIDO con la luminaria identificada.
     *
     * @return vacío si el reporte se puede programar
     */
    public static Optional<MotivoRechazoProgramacion> evaluar(TipoReporte tipo, EstadoReporte estado,
                                                              boolean tieneLuminaria) {
        if (tipo == TipoReporte.VINCULADO) {
            return Optional.of(VINCULADO);
        }
        return switch (estado) {
            case RECIBIDO -> tieneLuminaria ? Optional.empty() : Optional.of(SIN_LUMINARIA);
            case PROGRAMADO, REPARADO -> Optional.of(YA_PROGRAMADO);
            case CERRADO -> Optional.of(MotivoRechazoProgramacion.CERRADO);
            case ANULADO -> Optional.of(MotivoRechazoProgramacion.ANULADO);
        };
    }
}
