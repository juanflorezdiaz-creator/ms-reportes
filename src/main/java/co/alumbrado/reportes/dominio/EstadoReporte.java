package co.alumbrado.reportes.dominio;

import java.util.EnumSet;
import java.util.Set;

/** Estado público del reporte. Solo el principal tiene estado propio (modelo de dominio). */
public enum EstadoReporte {
    RECIBIDO,
    PROGRAMADO,
    REPARADO,
    CERRADO,
    ANULADO;

    /** Un principal activo bloquea que su luminaria tenga otro principal (índice reporte_un_activo_por_luminaria). */
    public boolean esActivo() {
        return this == RECIBIDO || this == PROGRAMADO || this == REPARADO;
    }

    public boolean esFinal() {
        return this == CERRADO || this == ANULADO;
    }

    /**
     * Transiciones del modelo de dominio. Los eventos de ms-operaciones pueden llegar atrasados: el consumidor solo
     * aplica una transición si está permitida desde el estado actual (catálogo de eventos).
     */
    public boolean puedePasarA(EstadoReporte nuevo) {
        return siguientes().contains(nuevo);
    }

    private Set<EstadoReporte> siguientes() {
        return switch (this) {
            case RECIBIDO -> EnumSet.of(PROGRAMADO, ANULADO);
            case PROGRAMADO -> EnumSet.of(REPARADO, ANULADO, RECIBIDO);
            case REPARADO -> EnumSet.of(CERRADO, PROGRAMADO);
            case CERRADO, ANULADO -> EnumSet.noneOf(EstadoReporte.class);
        };
    }
}
