package co.alumbrado.reportes.dominio;

import java.util.Optional;

/**
 * Regla 2 del modelo de dominio. EMERGENCIA: riesgo eléctrico (se evalúa primero). ALTA: reincidencia o 5 o más
 * reportes vinculados. NORMAL: el resto.
 *
 * Pendiente: "tramo oscuro" (3 o más luminarias contiguas apagadas en la misma vía) necesita que el catálogo
 * guarde la vía y el orden de cada luminaria; hoy no los tiene.
 */
public final class ReglasPrioridad {

    public static final int VINCULADOS_PARA_ALTA = 5;

    private ReglasPrioridad() {
    }

    public static Prioridad calcular(TipoFalla tipoFalla, boolean esReincidencia, int cantidadVinculados) {
        if (tipoFalla.tieneRiesgoElectrico()) {
            return Prioridad.EMERGENCIA;
        }
        if (esReincidencia || cantidadVinculados >= VINCULADOS_PARA_ALTA) {
            return Prioridad.ALTA;
        }
        return Prioridad.NORMAL;
    }

    /**
     * Recalcula la prioridad de un principal cuando le llega un vinculado. Solo sube: si el supervisor la
     * reclasificó, un vinculado no la baja. El vencimiento se cuenta desde la creación del principal.
     */
    public static Optional<CambioPrioridad> alVincular(PrincipalActivo principal, TipoFalla fallaDelVinculado) {
        int vinculados = principal.cantidadVinculados() + 1;
        Prioridad calculada = calcular(principal.tipoFalla(), principal.esReincidencia(), vinculados);
        if (fallaDelVinculado.tieneRiesgoElectrico()) {
            calculada = Prioridad.EMERGENCIA;
        }
        if (!calculada.esMasUrgenteQue(principal.prioridad())) {
            return Optional.empty();
        }
        String motivo = calculada == Prioridad.EMERGENCIA
                ? CambioPrioridad.MOTIVO_RIESGO_ELECTRICO
                : CambioPrioridad.MOTIVO_VINCULADOS;
        return Optional.of(new CambioPrioridad(calculada, calculada.venceEn(principal.creadoEn()), motivo));
    }
}
