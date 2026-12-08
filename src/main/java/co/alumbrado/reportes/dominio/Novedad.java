package co.alumbrado.reportes.dominio;

/**
 * Textos de la novedad que ve el ciudadano con su radicado (RF-05). Nunca muestran datos internos, como la
 * observación del auditor o el nombre del técnico.
 */
public final class Novedad {

    public static final String NUEVA_VISITA = "Se programó una nueva visita de la cuadrilla.";

    private Novedad() {
    }

    /**
     * Novedad de una visita sin reparación (regla 4). El motivo llega en VisitaSinReparacion con los valores de
     * ms-operaciones; uno desconocido muestra un texto general.
     */
    public static String deVisitaSinReparacion(String motivo) {
        if (motivo == null) {
            return "La cuadrilla visitó el punto y debe volver.";
        }
        return switch (motivo) {
            case "FALTA_MATERIAL" -> "En espera de material.";
            case "ACCESO_IMPEDIDO" -> "La cuadrilla no pudo acceder al punto; se programará una nueva visita.";
            case "CONDICIONES_INSEGURAS" -> "Condiciones inseguras en el punto; se programará una nueva visita.";
            case "REQUIERE_OTRA_CUADRILLA" -> "La reparación requiere una cuadrilla especializada.";
            case "FALLA_NO_CONSTATADA" -> "La cuadrilla encontró la luminaria funcionando; el caso está en revisión.";
            default -> "La cuadrilla visitó el punto y debe volver.";
        };
    }
}
