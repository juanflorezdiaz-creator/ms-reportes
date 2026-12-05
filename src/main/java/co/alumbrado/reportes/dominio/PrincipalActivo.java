package co.alumbrado.reportes.dominio;

import java.time.Instant;

/** Reporte principal en RECIBIDO, PROGRAMADO o REPARADO de una luminaria: los nuevos reportes se vinculan a él. */
public record PrincipalActivo(
        long id,
        Radicado radicado,
        EstadoReporte estado,
        Prioridad prioridad,
        TipoFalla tipoFalla,
        boolean esReincidencia,
        int cantidadVinculados,
        Instant creadoEn,
        int version) {
}
