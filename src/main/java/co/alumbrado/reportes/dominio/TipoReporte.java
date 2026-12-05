package co.alumbrado.reportes.dominio;

/** El primer reporte sobre una falla es PRINCIPAL; los siguientes sobre la misma falla son VINCULADOS (glosario). */
public enum TipoReporte {
    PRINCIPAL,
    VINCULADO
}
