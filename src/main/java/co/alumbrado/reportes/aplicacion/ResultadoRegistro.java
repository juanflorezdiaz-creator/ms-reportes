package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.dominio.TipoReporte;

/** Respuesta 201 de registrar una falla: radicado propio y tipo. */
public record ResultadoRegistro(String radicado, TipoReporte tipo) {
}
