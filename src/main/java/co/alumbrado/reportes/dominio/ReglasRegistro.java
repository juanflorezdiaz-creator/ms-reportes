package co.alumbrado.reportes.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Reglas 1 y 7 del modelo de dominio para un reporte nuevo. El reporte siempre se guarda y siempre recibe su
 * propio radicado; estas reglas solo deciden si queda PRINCIPAL o VINCULADO y con qué prioridad.
 *
 * - Luminaria confirmada con un principal activo (RECIBIDO, PROGRAMADO o REPARADO): VINCULADO a ese principal.
 *   Si el principal está REPARADO, ms-operaciones marca la visita con alerta al recibir ReporteRegistrado.
 * - Luminaria confirmada sin principal activo: PRINCIPAL en RECIBIDO; es reincidencia si la luminaria se cerró
 *   hace 30 días o menos.
 * - "No sé cuál es": PRINCIPAL en RECIBIDO con la luminaria pendiente de identificar.
 *
 * Nunca se vincula por cercanía: solo por la luminaria que la persona confirmó.
 */
public final class ReglasRegistro {

    public static final Duration VENTANA_REINCIDENCIA = Duration.ofDays(30);

    private ReglasRegistro() {
    }

    public static PlanRegistro planificar(
            Eleccion eleccion,
            TipoFalla tipoFalla,
            Optional<PrincipalActivo> principalActivo,
            Optional<CierreAnterior> ultimoCierre,
            Instant ahora) {

        if (eleccion.exigeLuminaria() && principalActivo.isPresent()) {
            PrincipalActivo principal = principalActivo.get();
            return new PlanRegistro(TipoReporte.VINCULADO, principal, null, null, null,
                    ReglasPrioridad.alVincular(principal, tipoFalla));
        }

        Long reincidenciaDe = null;
        if (eleccion.exigeLuminaria() && ultimoCierre.isPresent() && esReincidencia(ultimoCierre.get(), ahora)) {
            reincidenciaDe = ultimoCierre.get().reporteId();
        }
        Prioridad prioridad = ReglasPrioridad.calcular(tipoFalla, reincidenciaDe != null, 0);
        return new PlanRegistro(TipoReporte.PRINCIPAL, null, reincidenciaDe, prioridad, prioridad.venceEn(ahora),
                Optional.empty());
    }

    public static boolean esReincidencia(CierreAnterior cierre, Instant ahora) {
        return !cierre.cerradoEn().isBefore(ahora.minus(VENTANA_REINCIDENCIA));
    }
}
