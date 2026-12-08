package co.alumbrado.reportes.infraestructura.eventos;

import co.alumbrado.reportes.aplicacion.AplicarEventoOperaciones;
import co.alumbrado.reportes.aplicacion.AplicarEventoOperaciones.EventoEntrante;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Lee el stream eventos.operaciones con el grupo de consumo "ms-reportes" (ADR-0009, catálogo de eventos). Funciona
 * igual que el consumidor de ms-operaciones:
 *
 * - Si el servicio estuvo caído, retoma desde donde quedó: el grupo recuerda la última posición.
 * - Procesa de a un evento y en orden. Si uno falla, se detiene y lo reintenta en la siguiente vuelta antes de
 *   seguir, porque los eventos de un mismo productor deben aplicarse en orden.
 * - Un evento que falla 5 veces seguidas se copia a eventos.fallidos y se confirma, para no bloquear el stream.
 * - Confirma (XACK) solo después de que la transacción del evento se guardó.
 */
@Component
public class ConsumidorEventosOperaciones {

    private static final Logger log = LoggerFactory.getLogger(ConsumidorEventosOperaciones.class);
    static final int MAX_INTENTOS = 5;
    static final String STREAM_FALLIDOS = "eventos.fallidos";

    private final StringRedisTemplate redis;
    private final AplicarEventoOperaciones aplicar;
    private final ObjectMapper json;
    private final String stream;
    private final String grupo;
    private final String consumidor;
    private final Map<RecordId, Integer> intentos = new HashMap<>();
    private volatile boolean grupoListo;

    public ConsumidorEventosOperaciones(StringRedisTemplate redis, AplicarEventoOperaciones aplicar, ObjectMapper json,
                                        @Value("${eventos.consumo.stream}") String stream,
                                        @Value("${eventos.consumo.grupo}") String grupo,
                                        @Value("${eventos.consumo.consumidor}") String consumidor) {
        this.redis = redis;
        this.aplicar = aplicar;
        this.json = json;
        this.stream = stream;
        this.grupo = grupo;
        this.consumidor = consumidor;
    }

    /** @return cuántos eventos se procesaron (incluidos los repetidos, que se confirman sin efecto) */
    public synchronized int consumir() {
        asegurarGrupo();
        Consumer yo = Consumer.from(grupo, consumidor);
        // Primero lo que quedó pendiente (leído pero sin confirmar, por ejemplo por una caída); luego lo nuevo.
        int procesados = procesar(leer(yo, ReadOffset.from("0")));
        if (procesados >= 0) {
            int nuevos = procesar(leer(yo, ReadOffset.lastConsumed()));
            procesados += Math.max(nuevos, 0);
        }
        return Math.max(procesados, 0);
    }

    @SuppressWarnings("unchecked")
    private List<MapRecord<String, Object, Object>> leer(Consumer yo, ReadOffset desde) {
        List<MapRecord<String, Object, Object>> registros = redis.opsForStream()
                .read(yo, StreamReadOptions.empty().count(50), StreamOffset.create(stream, desde));
        return registros == null ? List.of() : registros;
    }

    /** @return eventos procesados, o -1 si uno falló y hay que detenerse para conservar el orden */
    private int procesar(List<MapRecord<String, Object, Object>> registros) {
        int n = 0;
        for (MapRecord<String, Object, Object> r : registros) {
            try {
                aplicar.aplicar(aEvento(r));
                confirmar(r.getId());
                n++;
            } catch (RuntimeException e) {
                int intento = intentos.merge(r.getId(), 1, Integer::sum);
                log.warn("Evento {} falló (intento {} de {}): {}", r.getId(), intento, MAX_INTENTOS, e.getMessage());
                if (intento < MAX_INTENTOS) {
                    return -1;
                }
                apartar(r, e);
                n++;
            }
        }
        return n;
    }

    private EventoEntrante aEvento(MapRecord<String, Object, Object> r) {
        Object sobre = r.getValue().get("sobre");
        if (sobre == null) {
            throw new IllegalArgumentException("Mensaje sin campo 'sobre'");
        }
        try {
            JsonNode s = json.readTree(sobre.toString());
            return new EventoEntrante(
                    UUID.fromString(s.get("event_id").asText()),
                    s.get("tipo").asText(),
                    s.path("entidad_id").asLong(0),
                    s.path("version_entidad").asInt(0),
                    instante(s.get("ocurrido_en")),
                    textoONulo(s.get("actor_id")),
                    textoONulo(s.get("actor_rol")),
                    textoONulo(s.get("correlation_id")),
                    s.get("payload"));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("El sobre no es JSON válido", e);
        } catch (NullPointerException e) {
            throw new IllegalArgumentException("Al sobre le falta event_id o tipo", e);
        }
    }

    private static String textoONulo(JsonNode n) {
        return n == null || n.isNull() ? null : n.asText();
    }

    private static Instant instante(JsonNode n) {
        String v = textoONulo(n);
        if (v == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(v).toInstant();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("ocurrido_en no es una fecha ISO-8601: " + v, e);
        }
    }

    private void apartar(MapRecord<String, Object, Object> r, RuntimeException e) {
        Map<String, String> campos = new HashMap<>();
        campos.put("stream", stream);
        campos.put("grupo", grupo);
        campos.put("id_original", r.getId().getValue());
        campos.put("error", String.valueOf(e.getMessage()));
        Object sobre = r.getValue().get("sobre");
        campos.put("sobre", sobre == null ? "" : sobre.toString());
        redis.opsForStream().add(StreamRecords.string(campos).withStreamKey(STREAM_FALLIDOS));
        log.error("Evento {} movido a {} después de {} intentos", r.getId(), STREAM_FALLIDOS, MAX_INTENTOS);
        confirmar(r.getId());
    }

    private void confirmar(RecordId id) {
        redis.opsForStream().acknowledge(stream, grupo, id);
        intentos.remove(id);
    }

    /**
     * Crea el grupo desde el inicio del stream si no existe (MKSTREAM: el stream puede no existir todavía si
     * ms-operaciones no ha publicado nada).
     */
    private void asegurarGrupo() {
        if (grupoListo) {
            return;
        }
        try {
            redis.opsForStream().createGroup(stream, ReadOffset.from("0"), grupo);
            log.info("Grupo {} creado en {}", grupo, stream);
        } catch (RuntimeException e) {
            if (!String.valueOf(causaRaiz(e).getMessage()).contains("BUSYGROUP")) {
                throw e;
            }
        }
        grupoListo = true;
    }

    private static Throwable causaRaiz(Throwable t) {
        Throwable actual = t;
        while (actual.getCause() != null && actual.getCause() != actual) {
            actual = actual.getCause();
        }
        return actual;
    }
}
