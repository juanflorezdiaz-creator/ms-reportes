package co.alumbrado.reportes.dominio;

/** Canal por el que llega el reporte. TELEFONO y PRESENCIAL son asistidos: los registra un operador. */
public enum Canal {
    WEB,
    MOVIL,
    TELEFONO,
    PRESENCIAL;

    public boolean esAsistido() {
        return this == TELEFONO || this == PRESENCIAL;
    }
}
