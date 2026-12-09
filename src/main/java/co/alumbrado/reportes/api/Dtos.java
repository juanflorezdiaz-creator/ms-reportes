package co.alumbrado.reportes.api;

import co.alumbrado.reportes.dominio.Canal;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.MotivoAnulacion;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.TipoFalla;
import co.alumbrado.reportes.dominio.TipoReporte;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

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

    /** Candidata para confirmar con la persona. distanciaM solo en la búsqueda por cercanía (Query 1). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LuminariaCandidata(String luminariaCodigo, String posteCodigo, Ubicacion ubicacion,
                                     Double distanciaM, boolean tienePrincipalActivo, String radicadoPrincipal,
                                     String direccion, String barrio) {

        public LuminariaCandidata(String luminariaCodigo, String posteCodigo, Ubicacion ubicacion, Double distanciaM,
                                  boolean tienePrincipalActivo, String radicadoPrincipal) {
            this(luminariaCodigo, posteCodigo, ubicacion, distanciaM, tienePrincipalActivo, radicadoPrincipal, null,
                    null);
        }
    }

    public record SolicitudUrlFotoReferencia(@NotBlank String tipoContenido, @NotBlank String sha256) {
    }

    public record UrlFirmada(String clave, String urlSubida, OffsetDateTime expiraEn) {
    }

    // ---------- Actions 2 a 6 ----------

    public record Vinculacion(@NotBlank @Size(max = 20) String radicadoPrincipal) {
    }

    public record VinculoResultado(String radicado, String radicadoPrincipal) {
    }

    public record Desvinculacion(@Size(max = 30) String luminariaCodigo) {
    }

    public record RadicadoEstado(String radicado, EstadoReporte estado) {
    }

    public record IdentificacionLuminaria(@NotBlank @Size(max = 30) String luminariaCodigo) {
    }

    public record LuminariaIdentificada(String radicado, String luminariaCodigo) {
    }

    public record Anulacion(@NotNull MotivoAnulacion motivo, @JsonProperty("radicado_a_promover") @Size(max = 20) String radicadoAPromover) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record AnulacionResultado(String radicado, EstadoReporte estado, MotivoAnulacion motivo,
                                     List<String> vinculadosAnulados, String radicadoPromovido) {
    }

    public record Reclasificacion(@NotNull Prioridad prioridad, @NotBlank @Size(max = 200) String motivo) {
    }

    public record PrioridadResultado(Prioridad prioridad, OffsetDateTime venceEn) {
    }

    // ---------- Consultas internas ----------

    public record ReporteResumen(String radicado, String luminariaCodigo, TipoReporte tipo, String zona,
                                 EstadoReporte estado, Prioridad prioridad, OffsetDateTime venceEn) {
    }

    public record PaginaReportes(List<ReporteResumen> elementos, int pagina, int tamano, long total) {
    }

    public record ReporteSinLuminaria(String radicado, Ubicacion ubicacion, String referencias, TipoFalla tipoFalla,
                                      Prioridad prioridad, String zona, OffsetDateTime creadoEn) {
    }

    public record ReporteDetalle(
            String radicado,
            TipoReporte tipo,
            String radicadoPrincipal,
            EstadoReporte estado,
            Prioridad prioridad,
            OffsetDateTime venceEn,
            TipoFalla tipoFalla,
            String descripcion,
            Canal canal,
            String luminariaCodigo,
            String posteCodigo,
            String direccion,
            String barrio,
            String zona,
            Ubicacion ubicacion,
            String novedad,
            int cantidadVinculados,
            String reincidenciaDe,
            boolean tieneFotoReferencia,
            OffsetDateTime creadoEn) {
    }

    public record Zona(int id, String codigo, String nombre) {
    }

    public record ImportacionResultado(int creados, int actualizados) {
    }
}
