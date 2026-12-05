package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.dominio.Canal;
import co.alumbrado.reportes.dominio.Eleccion;
import co.alumbrado.reportes.dominio.TipoFalla;

/** Datos para registrar una falla (Action 1), ya validados en su forma por la capa API. */
public record SolicitudRegistro(
        double lat,
        double lon,
        TipoFalla tipoFalla,
        Canal canal,
        Eleccion eleccion,
        String luminariaCodigo,
        String descripcion,
        String fotoReferenciaClave,
        Contacto contacto) {

    public record Contacto(String telefono, String correo, boolean aceptaAvisoPrivacidad, boolean aceptaAvisos) {
    }
}
