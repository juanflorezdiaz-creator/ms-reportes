package co.alumbrado.reportes.salud;

import co.alumbrado.reportes.aplicacion.AlmacenFotos;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Salud del servicio (ADR-0016, guía de la clase 8).
 * /ping: el proceso vive (no toca dependencias). /health: base de datos, Redis y S3 responden; si no, 503.
 */
@RestController
public class SaludControlador {

    private final JdbcClient jdbc;
    private final StringRedisTemplate redis;
    private final AlmacenFotos fotos;

    public SaludControlador(JdbcClient jdbc, StringRedisTemplate redis, AlmacenFotos fotos) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.fotos = fotos;
    }

    @GetMapping("/ping")
    public Map<String, String> ping() {
        return Map.of("estado", "ok");
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, String> dependencias = new LinkedHashMap<>();
        dependencias.put("db-reportes", revisar(() -> jdbc.sql("SELECT 1").query(Integer.class).single() == 1));
        dependencias.put("redis-eventos", revisar(() -> "PONG".equalsIgnoreCase(
                redis.execute((RedisCallback<String>) c -> c.ping()))));
        dependencias.put("s3", revisar(fotos::disponible));
        boolean todoBien = dependencias.values().stream().allMatch("ok"::equals);

        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("estado", todoBien ? "ok" : "degradado");
        cuerpo.put("dependencias", dependencias);
        return ResponseEntity.status(todoBien ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(cuerpo);
    }

    private static String revisar(BooleanSupplier prueba) {
        try {
            return prueba.getAsBoolean() ? "ok" : "falla";
        } catch (RuntimeException e) {
            return "falla";
        }
    }
}
