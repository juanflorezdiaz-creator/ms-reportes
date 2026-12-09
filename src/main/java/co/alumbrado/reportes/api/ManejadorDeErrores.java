package co.alumbrado.reportes.api;

import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.LuminariaConPrincipalActivo;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Traduce los errores al formato común {codigo, mensaje, detalle} (ADR-0016). */
@RestControllerAdvice
public class ManejadorDeErrores {

    private static final Logger log = LoggerFactory.getLogger(ManejadorDeErrores.class);

    @ExceptionHandler(ErrorDeNegocio.class)
    ResponseEntity<ErrorRespuesta> negocio(ErrorDeNegocio e) {
        HttpStatus estado = switch (e.tipo()) {
            case DATOS_INVALIDOS -> HttpStatus.BAD_REQUEST;
            case NO_AUTORIZADO -> HttpStatus.FORBIDDEN;
            case NO_ENCONTRADO -> HttpStatus.NOT_FOUND;
            case CONFLICTO -> HttpStatus.CONFLICT;
        };
        String radicadoPrincipal = e instanceof LuminariaConPrincipalActivo c ? c.radicadoPrincipal() : null;
        return ResponseEntity.status(estado)
                .body(new ErrorRespuesta(e.codigo(), e.getMessage(), e.detalle(), radicadoPrincipal));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorRespuesta> validacion(MethodArgumentNotValidException e) {
        String campos = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return invalidos("Hay datos inválidos en la petición.", campos);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class, MissingServletRequestPartException.class})
    ResponseEntity<ErrorRespuesta> formato(Exception e) {
        return invalidos("La petición no tiene el formato esperado.", null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorRespuesta> archivoGrande(MaxUploadSizeExceededException e) {
        return invalidos("El archivo supera el tamaño máximo permitido.", "archivo");
    }

    /** Dos peticiones con la misma Idempotency-Key o el mismo radicado al mismo tiempo. */
    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<ErrorRespuesta> duplicado(DuplicateKeyException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorRespuesta("CONFLICTO_CONCURRENTE",
                "Otra petición igual se está procesando. Intente de nuevo en unos segundos.", null));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ErrorRespuesta> rutaDesconocida(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorRespuesta("RUTA_DESCONOCIDA", "La ruta no existe.", null));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorRespuesta> metodo(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(new ErrorRespuesta("METODO_NO_PERMITIDO", "Método no permitido en esta ruta.", null));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorRespuesta> inesperado(Exception e) {
        log.error("Error no controlado", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorRespuesta("ERROR_INTERNO", "Ocurrió un error inesperado.", null));
    }

    private static ResponseEntity<ErrorRespuesta> invalidos(String mensaje, String detalle) {
        return ResponseEntity.badRequest().body(new ErrorRespuesta("DATOS_INVALIDOS", mensaje, detalle));
    }
}
