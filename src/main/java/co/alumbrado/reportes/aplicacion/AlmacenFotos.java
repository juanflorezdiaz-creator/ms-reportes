package co.alumbrado.reportes.aplicacion;

import java.time.Instant;

/** Fotos de referencia del ciudadano en S3. En la base solo queda la clave del objeto (ADR-0001). */
public interface AlmacenFotos {

    /** Firma una URL de subida a pendientes/referencias/ válida 5 minutos (saga 7). */
    UrlSubida firmarSubidaReferencia(String tipoContenido, String sha256);

    /**
     * Comprueba que la foto subida exista y la copia de pendientes/referencias/ a referencias/.
     * Devuelve la clave definitiva. Lo que quede en pendientes/ lo borra la regla de ciclo de vida a los 7 días.
     */
    String confirmarReferencia(String clavePendiente);

    boolean disponible();

    record UrlSubida(String clave, String url, Instant expiraEn) {
    }
}
