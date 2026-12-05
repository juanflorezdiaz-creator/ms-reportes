package co.alumbrado.reportes.dominio;

import java.time.Instant;

/** Último principal CERRADO de una luminaria y cuándo se cerró; sirve para detectar reincidencias. */
public record CierreAnterior(long reporteId, Instant cerradoEn) {
}
