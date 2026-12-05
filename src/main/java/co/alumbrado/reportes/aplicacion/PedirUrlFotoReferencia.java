package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.AlmacenFotos.UrlSubida;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Action 18: URL firmada para que el ciudadano suba la foto de referencia directo a S3 (saga 7). */
@Service
public class PedirUrlFotoReferencia {

    static final Set<String> TIPOS_PERMITIDOS = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Pattern SHA256 = Pattern.compile("^[a-fA-F0-9]{64}$");

    private final AlmacenFotos fotos;

    public PedirUrlFotoReferencia(AlmacenFotos fotos) {
        this.fotos = fotos;
    }

    public UrlSubida ejecutar(String tipoContenido, String sha256) {
        if (tipoContenido == null || !TIPOS_PERMITIDOS.contains(tipoContenido)) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "La foto debe ser image/jpeg, image/png o image/webp.", "tipo_contenido");
        }
        if (sha256 == null || !SHA256.matcher(sha256).matches()) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "El sha256 debe tener 64 caracteres hexadecimales.", "sha256");
        }
        return fotos.firmarSubidaReferencia(tipoContenido, sha256.toLowerCase());
    }
}
