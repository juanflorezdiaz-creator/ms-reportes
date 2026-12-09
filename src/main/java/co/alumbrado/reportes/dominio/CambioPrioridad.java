package co.alumbrado.reportes.dominio;

import java.time.Instant;

/** Nueva prioridad de un principal, con su vencimiento y el motivo (va en el evento ReportePriorizado). */
public record CambioPrioridad(Prioridad nueva, Instant venceEn, String motivo) {

    public static final String MOTIVO_RIESGO_ELECTRICO = "RIESGO_ELECTRICO_REPORTADO";
    public static final String MOTIVO_VINCULADOS = "CINCO_O_MAS_VINCULADOS";
    public static final String MOTIVO_REINCIDENCIA = "REINCIDENCIA";
}
