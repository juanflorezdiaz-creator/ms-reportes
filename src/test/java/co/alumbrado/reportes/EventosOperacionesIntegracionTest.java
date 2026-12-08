package co.alumbrado.reportes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.alumbrado.reportes.aplicacion.AlmacenFotos;
import co.alumbrado.reportes.dominio.Novedad;
import co.alumbrado.reportes.infraestructura.eventos.ConsumidorEventosOperaciones;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Sagas 1 a 6 desde el lado de ms-reportes: las pruebas hacen de ms-operaciones escribiendo en eventos.operaciones y
 * llaman al consumidor a mano (el programado está apagado). Cada prueba usa una luminaria distinta del catálogo de
 * prueba, porque comparten la base.
 */
@SpringBootTest(properties = {
        "spring.flyway.locations=classpath:db/migration,classpath:db/datos-prueba",
        "eventos.publicador.activo=false",
        "eventos.consumo.activo=false"
})
@AutoConfigureMockMvc
@Testcontainers
class EventosOperacionesIntegracionTest {

    private static final String STREAM = "eventos.operaciones";

    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", DB::getJdbcUrl);
        r.add("spring.datasource.username", DB::getUsername);
        r.add("spring.datasource.password", DB::getPassword);
        r.add("spring.data.redis.url", () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
    }

    @MockBean
    AlmacenFotos fotos;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    ObjectMapper json;

    @Autowired
    ConsumidorEventosOperaciones consumidor;

    // ---------- Saga 1, regla 4, saga 2, saga 3 y cierre ----------

    @Test
    void laRutaProgramaElReporteYLasVisitasLoLlevanHastaCerrado() throws Exception {
        String radicado = registrar("LUM-0381-A");
        long id = idDe(radicado);

        publicar("RutaAsignada", 10, ruta(10, 100, id), "sup-1", "SUPERVISOR");
        consumidor.consumir();
        assertThat(columna(id, "estado")).isEqualTo("PROGRAMADO");
        assertThat(columna(id, "orden_id")).isEqualTo("100");
        assertThat(ultimoEvento(id).get("tipo").asText()).isEqualTo("ReporteProgramado");
        assertThat(ultimoEvento(id).get("payload").get("orden_id").asLong()).isEqualTo(100);

        publicar("VisitaSinReparacion", 100, orden(100, id, Map.of("visita_id", 500, "motivo", "FALTA_MATERIAL")),
                "tec-1", "TECNICO");
        consumidor.consumir();
        assertThat(columna(id, "estado")).isEqualTo("PROGRAMADO");
        mvc.perform(get("/reportes/{radicado}", radicado))
                .andExpect(jsonPath("$.estado").value("PROGRAMADO"))
                .andExpect(jsonPath("$.novedad").value("En espera de material."));

        publicar("OrdenReprogramada", 100, orden(100, id, Map.of("ruta_id", 11)), "sup-1", "SUPERVISOR");
        consumidor.consumir();
        assertThat(columna(id, "novedad")).isNull();

        publicar("ReparacionRegistrada", 100, orden(100, id, Map.of("visita_id", 501, "tecnico_id", "tec-1")),
                "tec-1", "TECNICO");
        consumidor.consumir();
        assertThat(columna(id, "estado")).isEqualTo("REPARADO");
        assertThat(ultimoEvento(id).get("tipo").asText()).isEqualTo("ReporteReparado");
        assertThat(ultimoEvento(id).get("payload").get("visita_id").asLong()).isEqualTo(501);

        // Saga 3: el auditor rechaza; el reporte vuelve a PROGRAMADO con el auditor como actor del historial.
        publicar("CierreRechazado", 100, orden(100, id, Map.of("visita_id", 501, "auditor_id", "aud-1",
                "observacion", "La foto no muestra el poste")), "aud-1", "AUDITOR");
        consumidor.consumir();
        assertThat(columna(id, "estado")).isEqualTo("PROGRAMADO");
        assertThat(columna(id, "novedad")).isEqualTo(Novedad.NUEVA_VISITA);
        assertThat(ultimoEvento(id).get("tipo").asText()).isEqualTo("ReporteReabierto");
        var historial = jdbc.sql("""
                        SELECT actor_id, actor_rol, evento_origen_id FROM historial_estado
                        WHERE reporte_id = :id ORDER BY id DESC LIMIT 1
                        """).param("id", id).query().singleRow();
        assertThat(historial.get("actor_id")).isEqualTo("aud-1");
        assertThat(historial.get("actor_rol")).isEqualTo("AUDITOR");
        assertThat(historial.get("evento_origen_id")).isNotNull();

        publicar("ReparacionRegistrada", 100, orden(100, id, Map.of("visita_id", 502)), "tec-1", "TECNICO");
        publicar("CierreAprobado", 100, orden(100, id, Map.of("visita_id", 502, "auditor_id", "aud-1")),
                "aud-1", "AUDITOR");
        consumidor.consumir();
        assertThat(columna(id, "estado")).isEqualTo("CERRADO");
        assertThat(ultimoEvento(id).get("tipo").asText()).isEqualTo("ReporteCerrado");
        mvc.perform(get("/reportes/{radicado}", radicado)).andExpect(jsonPath("$.estado").value("CERRADO"));

        // Una reparación atrasada no deshace el cierre ni publica nada.
        int eventosAntes = eventosDe(id);
        publicar("ReparacionRegistrada", 100, orden(100, id, Map.of("visita_id", 503)), "tec-1", "TECNICO");
        consumidor.consumir();
        assertThat(columna(id, "estado")).isEqualTo("CERRADO");
        assertThat(eventosDe(id)).isEqualTo(eventosAntes);
    }

    @Test
    void unEventoRepetidoSeAplicaUnaSolaVez() throws Exception {
        long id = idDe(registrar("LUM-0382-A"));
        String sobre = sobre("RutaAsignada", 20, ruta(20, 200, id), "sup-1", "SUPERVISOR");
        publicarCrudo("RutaAsignada", sobre);
        publicarCrudo("RutaAsignada", sobre);
        consumidor.consumir();

        Integer programados = jdbc.sql("SELECT count(*) FROM outbox WHERE entidad_id = :id AND tipo = 'ReporteProgramado'")
                .param("id", id).query(Integer.class).single();
        assertThat(programados).isEqualTo(1);
        assertThat(columna(id, "version")).isEqualTo("1");
    }

    // ---------- Compensaciones ----------

    @Test
    void noSeProgramaNiSeReparaUnReporteAnulado() throws Exception {
        long id = idDe(registrar("LUM-0383-A"));
        jdbc.sql("UPDATE reporte SET estado = 'ANULADO', motivo_anulacion = 'REPORTE_FALSO' WHERE id = :id")
                .param("id", id).update();

        publicar("RutaAsignada", 30, ruta(30, 300, id), "sup-1", "SUPERVISOR");
        consumidor.consumir();
        JsonNode rechazo = ultimoEvento(id);
        assertThat(rechazo.get("tipo").asText()).isEqualTo("ProgramacionRechazada");
        assertThat(rechazo.get("payload").get("motivo").asText()).isEqualTo("ANULADO");
        assertThat(rechazo.get("payload").get("orden_id").asLong()).isEqualTo(300);
        assertThat(rechazo.get("causation_id").asText()).isNotBlank();

        // Saga 4: la cuadrilla reparó sin señal antes de enterarse de la anulación.
        publicar("ReparacionRegistrada", 300, orden(300, id, Map.of("visita_id", 600)), "tec-1", "TECNICO");
        consumidor.consumir();
        JsonNode noAplicada = ultimoEvento(id);
        assertThat(noAplicada.get("tipo").asText()).isEqualTo("ReparacionNoAplicada");
        assertThat(noAplicada.get("payload").get("motivo").asText()).isEqualTo("REPORTE_ANULADO");
        assertThat(columna(id, "estado")).isEqualTo("ANULADO");
    }

    @Test
    void sinLuminariaODesconocidoLaProgramacionSeRechaza() throws Exception {
        String sinLuminaria = radicadoDe(mvc.perform(post("/reportes").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ubicacion": {"lat": 3.4300, "lon": -76.5300}, "tipo_falla": "APAGADA",
                                 "canal": "WEB", "eleccion": "no_se"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        long id = idDe(sinLuminaria);
        long desconocido = 999_999L;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ruta_id", 40);
        payload.put("cuadrilla_id", 1);
        payload.put("fecha", "2026-12-10");
        payload.put("ordenes", List.of(
                Map.of("orden_id", 400, "reporte_id", id, "posicion", 1),
                Map.of("orden_id", 401, "reporte_id", desconocido, "posicion", 2)));
        publicar("RutaAsignada", 40, payload, "sup-1", "SUPERVISOR");
        consumidor.consumir();

        assertThat(columna(id, "estado")).isEqualTo("RECIBIDO");
        assertThat(ultimoEvento(id).get("payload").get("motivo").asText()).isEqualTo("SIN_LUMINARIA");
        assertThat(ultimoEvento(desconocido).get("payload").get("motivo").asText()).isEqualTo("REPORTE_DESCONOCIDO");
    }

    // ---------- Saga 6: retiro de una orden ----------

    @Test
    void soloElRetiroDelSupervisorDevuelveElReporteARecibido() throws Exception {
        long id = idDe(registrar("LUM-0384-A"));
        publicar("RutaAsignada", 50, ruta(50, 500, id), "sup-1", "SUPERVISOR");
        consumidor.consumir();
        assertThat(columna(id, "estado")).isEqualTo("PROGRAMADO");

        // Una cancelación de otra orden o con otro motivo no lo toca.
        publicar("OrdenCancelada", 499, orden(499, id, Map.of("motivo", "RETIRADA_POR_SUPERVISOR")), "sup-1",
                "SUPERVISOR");
        publicar("OrdenCancelada", 500, orden(500, id, Map.of("motivo", "PROGRAMACION_RECHAZADA")), "ms-operaciones",
                "SISTEMA");
        consumidor.consumir();
        assertThat(columna(id, "estado")).isEqualTo("PROGRAMADO");

        publicar("OrdenCancelada", 500, orden(500, id, Map.of("motivo", "RETIRADA_POR_SUPERVISOR")), "sup-1",
                "SUPERVISOR");
        consumidor.consumir();
        assertThat(columna(id, "estado")).isEqualTo("RECIBIDO");
        assertThat(columna(id, "orden_id")).isNull();
        assertThat(ultimoEvento(id).get("tipo").asText()).isEqualTo("ReporteDesprogramado");
    }

    // ---------- Ayudas ----------

    private String registrar(String luminaria) throws Exception {
        String respuesta = mvc.perform(post("/reportes").contentType(MediaType.APPLICATION_JSON).content("""
                        {"ubicacion": {"lat": 3.4372, "lon": -76.5225}, "tipo_falla": "APAGADA", "canal": "MOVIL",
                         "eleccion": "luminaria_confirmada", "luminaria_codigo": "%s"}
                        """.formatted(luminaria)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipo").value("PRINCIPAL"))
                .andReturn().getResponse().getContentAsString();
        return radicadoDe(respuesta);
    }

    private String radicadoDe(String respuesta) throws Exception {
        return json.readTree(respuesta).get("radicado").asText();
    }

    private long idDe(String radicado) {
        return jdbc.sql("SELECT id FROM reporte WHERE radicado = :r").param("r", radicado).query(Long.class).single();
    }

    private String columna(long id, String columna) {
        return jdbc.sql("SELECT " + columna + "::text FROM reporte WHERE id = :id")
                .param("id", id).query(String.class).optional().orElse(null);
    }

    private JsonNode ultimoEvento(long entidadId) throws Exception {
        String sobre = jdbc.sql("SELECT sobre::text FROM outbox WHERE entidad_id = :id ORDER BY secuencia DESC LIMIT 1")
                .param("id", entidadId).query(String.class).single();
        return json.readTree(sobre);
    }

    private int eventosDe(long entidadId) {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE entidad_id = :id")
                .param("id", entidadId).query(Integer.class).single();
    }

    private static Map<String, Object> ruta(long rutaId, long ordenId, long reporteId) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("ruta_id", rutaId);
        p.put("cuadrilla_id", 1);
        p.put("fecha", "2026-12-10");
        p.put("ordenes", List.of(Map.of("orden_id", ordenId, "reporte_id", reporteId, "posicion", 1)));
        return p;
    }

    private static Map<String, Object> orden(long ordenId, long reporteId, Map<String, Object> extra) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("orden_id", ordenId);
        p.put("reporte_id", reporteId);
        p.putAll(extra);
        return p;
    }

    private void publicar(String tipo, long entidadId, Map<String, Object> payload, String actorId, String actorRol)
            throws Exception {
        publicarCrudo(tipo, sobre(tipo, entidadId, payload, actorId, actorRol));
    }

    /** Sobre común del catálogo de eventos, como lo escribe el outbox de ms-operaciones. */
    private String sobre(String tipo, long entidadId, Map<String, Object> payload, String actorId, String actorRol)
            throws Exception {
        String ahora = OffsetDateTime.now(ZoneOffset.ofHours(-5)).toString();
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("event_id", UUID.randomUUID().toString());
        s.put("tipo", tipo);
        s.put("version_esquema", 1);
        s.put("entidad_id", entidadId);
        s.put("version_entidad", 0);
        s.put("ocurrido_en", ahora);
        s.put("registrado_en", ahora);
        s.put("actor_id", actorId);
        s.put("actor_rol", actorRol);
        s.put("correlation_id", UUID.randomUUID().toString());
        s.put("causation_id", null);
        s.put("payload", payload);
        return json.writeValueAsString(s);
    }

    private void publicarCrudo(String tipo, String sobre) {
        redis.opsForStream().add(StreamRecords.string(Map.of("tipo", tipo, "sobre", sobre)).withStreamKey(STREAM));
    }
}
