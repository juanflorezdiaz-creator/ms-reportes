package co.alumbrado.reportes.infraestructura.s3;

import co.alumbrado.reportes.aplicacion.AlmacenFotos;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * Fotos de referencia del ciudadano en el bucket alumbrado-evidencias (saga 7):
 * pendientes/referencias/{uuid}.{ext} hasta que se registra el reporte, y referencias/{uuid}.{ext} después.
 */
@Component
public class S3AlmacenFotos implements AlmacenFotos {

    static final String PREFIJO_PENDIENTE = "pendientes/referencias/";
    static final String PREFIJO_DEFINITIVO = "referencias/";
    static final Duration VIGENCIA_URL = Duration.ofMinutes(5);
    private static final Pattern CLAVE_PENDIENTE =
            Pattern.compile("^pendientes/referencias/[0-9a-f-]{36}\\.(jpg|png|webp)$");
    private static final Map<String, String> EXTENSIONES =
            Map.of("image/jpeg", "jpg", "image/png", "png", "image/webp", "webp");

    private final S3Client s3;
    private final S3Presigner firmador;
    private final String bucket;

    public S3AlmacenFotos(S3Client s3, S3Presigner firmador, PropiedadesS3 propiedades) {
        this.s3 = s3;
        this.firmador = firmador;
        this.bucket = propiedades.bucket();
    }

    /**
     * La app debe subir la foto con PUT a la URL, enviando las cabeceras Content-Type y x-amz-meta-sha256 con
     * los mismos valores que pidió; si no coinciden, S3 rechaza la firma.
     */
    @Override
    public UrlSubida firmarSubidaReferencia(String tipoContenido, String sha256) {
        String clave = PREFIJO_PENDIENTE + UUID.randomUUID() + "." + EXTENSIONES.get(tipoContenido);
        PutObjectRequest subida = PutObjectRequest.builder()
                .bucket(bucket)
                .key(clave)
                .contentType(tipoContenido)
                .metadata(Map.of("sha256", sha256))
                .build();
        PresignedPutObjectRequest firmada = firmador.presignPutObject(PutObjectPresignRequest.builder()
                .signatureDuration(VIGENCIA_URL)
                .putObjectRequest(subida)
                .build());
        return new UrlSubida(clave, firmada.url().toString(), firmada.expiration());
    }

    @Override
    public String confirmarReferencia(String clavePendiente) {
        if (!CLAVE_PENDIENTE.matcher(clavePendiente).matches()) {
            throw fotoDesconocida(clavePendiente);
        }
        try {
            s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(clavePendiente).build());
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw fotoDesconocida(clavePendiente);
            }
            throw e;
        }
        String definitiva = PREFIJO_DEFINITIVO + clavePendiente.substring(PREFIJO_PENDIENTE.length());
        s3.copyObject(CopyObjectRequest.builder()
                .sourceBucket(bucket).sourceKey(clavePendiente)
                .destinationBucket(bucket).destinationKey(definitiva)
                .build());
        return definitiva;
    }

    @Override
    public boolean disponible() {
        try {
            s3.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
            return true;
        } catch (SdkException e) {
            return false;
        }
    }

    private static ErrorDeNegocio fotoDesconocida(String clave) {
        return ErrorDeNegocio.datosInvalidos("FOTO_DESCONOCIDA",
                "La foto de referencia no existe o venció. Pida una URL nueva y súbala otra vez.", clave);
    }
}
