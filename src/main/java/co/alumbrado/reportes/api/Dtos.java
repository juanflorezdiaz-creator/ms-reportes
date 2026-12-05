package co.alumbrado.reportes.api;

import co.alumbrado.reportes.dominio.Canal;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.TipoFalla;
import co.alumbrado.reportes.dominio.TipoReporte;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

/**
 * Cuerpos de petición y respuesta, iguales a los esquemas de docs/api.yml. Los nombres JSON van en snake_case
 * (spring.jackson.property-naming-strategy), por ejemplo tipoFalla ↔ tipo_falla.
 */
public final class Dtos {

    private Dtos() {
    }

    public record Ubicacion(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double lon) {
    }

    public record Contacto(
            @Size(max = 20) String telefono,
            @Email @Size(max = 120) String correo,
            @NotNull Boolean aceptaAvisoPrivacidad,
            Boolean aceptaAvisos) {
    }

    public record RegistroReporte(
            @NotNull @Valid Ubicacion ubicacion,
            @NotNull TipoFalla tipoFalla,
            @NotNull Canal canal,
            @NotBlank String eleccion,
            @Size(max = 30) String luminariaCodigo,
            @Size(max = 500) String descripcion,
            @Size(max = 200) String fotoReferenciaClave,
            @Valid Contacto contacto) {
    }

    public record ReporteRegistrado(String radicado, TipoReporte tipo) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record EstadoPublico(String radicado, EstadoReporte estado, OffsetDateTime ultimoCambio, String novedad) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LuminariaCandidata(String luminariaCodigo, String posteCodigo, Ubicacion ubicacion,
                                     Double distanciaM, boolean tienePrincipalActivo, String radicadoPrincipal) {
    }

    public record SolicitudUrlFotoReferencia(@NotBlank String tipoContenido, @NotBlank String sha256) {
    }

    public record UrlFirmada(String clave, String urlSubida, OffsetDateTime expiraEn) {
    }
}
