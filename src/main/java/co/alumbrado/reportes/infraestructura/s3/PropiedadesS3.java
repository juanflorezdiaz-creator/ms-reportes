package co.alumbrado.reportes.infraestructura.s3;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param endpoint        dirección de S3 dentro de la red de Docker (verificar y copiar objetos)
 * @param endpointPublico dirección que usan el navegador y el teléfono (firmar URLs)
 */
@ConfigurationProperties(prefix = "s3")
public record PropiedadesS3(String endpoint, String endpointPublico, String region, String accessKey,
                            String secretKey, String bucket) {
}
