package co.alumbrado.reportes.dominio;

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
}
