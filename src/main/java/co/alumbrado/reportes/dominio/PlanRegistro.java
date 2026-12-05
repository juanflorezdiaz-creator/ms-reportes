package co.alumbrado.reportes.dominio;

import java.time.Instant;
import java.util.Optional;

/**
 * Resultado de aplicar las reglas a un reporte nuevo: qué tipo de reporte se crea y qué cambia en su principal.
 *
 * @param tipo             PRINCIPAL o VINCULADO
 * @param principal        principal al que se vincula (solo VINCULADO)
 * @param reincidenciaDe   id del principal cerrado hace 30 días o menos (solo PRINCIPAL por reincidencia)
 * @param prioridad        prioridad del nuevo principal (nula para un VINCULADO)
 * @param venceEn          vencimiento del nuevo principal (nulo para un VINCULADO)
 * @param cambioPrincipal  nueva prioridad del principal, si el vinculado la sube
 */
public record PlanRegistro(
        TipoReporte tipo,
        PrincipalActivo principal,
        Long reincidenciaDe,
        Prioridad prioridad,
        Instant venceEn,
        Optional<CambioPrioridad> cambioPrincipal) {

    public boolean esVinculado() {
        return tipo == TipoReporte.VINCULADO;
    }

    public boolean esReincidencia() {
        return reincidenciaDe != null;
    }
}
