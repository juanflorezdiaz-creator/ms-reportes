package co.alumbrado.reportes.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Formato común de error (ADR-0016). radicadoPrincipal solo aparece en el 409 LUMINARIA_CON_PRINCIPAL_ACTIVO
 * (esquema ConflictoPrincipal).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorRespuesta(String codigo, String mensaje, String detalle, String radicadoPrincipal) {

    public ErrorRespuesta(String codigo, String mensaje, String detalle) {
        this(codigo, mensaje, detalle, null);
    }
}
