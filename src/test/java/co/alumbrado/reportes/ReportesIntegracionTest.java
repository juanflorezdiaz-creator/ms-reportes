package co.alumbrado.reportes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.alumbrado.reportes.aplicacion.AlmacenFotos;
import co.alumbrado.reportes.infraestructura.eventos.PublicadorOutbox;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Prueba de punta a punta de JS 1.1 y JS 1.2 contra PostgreSQL + PostGIS y Redis reales (Testcontainers).
 * Solo S3 se simula. El catálogo es el de db/datos-prueba (postes P-0381 a P-0391).
 * Cada prueba usa una luminaria distinta, porque comparten la base.
 */
@SpringBootTest(properties = {
        "spring.flyway.locations=classpath:db/migration,classpath:db/datos-prueba",
        "eventos.publicador.activo=false",
        "eventos.consumo.activo=false"
})
@AutoConfigureMockMvc
@Testcontainers
class ReportesIntegracionTest {

    private static final String RADICADO = "^AP-\\d{4}-[0-9A-Z]{6}$";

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
    PublicadorOutbox publicador;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    ObjectMapper json;

    // ---------- JS 1.1 y JS 1.2: registrar y consultar ----------

    @Test
    void registraUnPrincipalYLoConsultaConSuRadicado() throws Exception {
        String radicado = radicadoDe(registrar(cuerpo("LUM-0381-A", "luminaria_confirmada", "MOVIL", "APAGADA"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipo").value("PRINCIPAL"))
                .andExpect(jsonPath("$.radicado").value(matchesPattern(RADICADO))));

        mvc.perform(get("/reportes/{radicado}", radicado))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.radicado").value(radicado))
                .andExpect(jsonPath("$.estado").value("RECIBIDO"))
                .andExpect(jsonPath("$.ultimo_cambio").isNotEmpty())
                .andExpect(jsonPath("$.novedad").value(nullValue()));

        // El segundo reporte de la misma luminaria queda vinculado, con su propio radicado.
        String vinculado = radicadoDe(registrar(cuerpo("LUM-0381-A", "luminaria_confirmada", "WEB", "APAGADA"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipo").value("VINCULADO")));
        assertThat(vinculado).isNotEqualTo(radicado);

        // Un vinculado muestra el estado de su principal.
        mvc.perform(get("/reportes/{radicado}", vinculado))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.radicado").value(vinculado))
                .andExpect(jsonPath("$.estado").value("RECIBIDO"));

        Long principalDelVinculado = jdbc.sql("""
                        SELECT v.principal_id FROM reporte v WHERE v.radicado = :r
                        """).param("r", vinculado).query(Long.class).single();
        Long idPrincipal = jdbc.sql("SELECT id FROM reporte WHERE radicado = :r")
                .param("r", radicado).query(Long.class).single();
        assertThat(principalDelVinculado).isEqualTo(idPrincipal);
    }

    @Test
    void noSeQuedaPrincipalSinLuminariaConZonaYEmergencia() throws Exception {
        String radicado = radicadoDe(registrar("""
                {"ubicacion": {"lat": 3.4300, "lon": -76.5300}, "tipo_falla": "POSTE_CAIDO",
                 "canal": "WEB", "eleccion": "no_se", "descripcion": "Poste en el andén"}
                """).andExpect(status().isCreated()).andExpect(jsonPath("$.tipo").value("PRINCIPAL")));

        var fila = jdbc.sql("""
                        SELECT r.luminaria_id, z.codigo AS zona, r.prioridad, r.estado,
                               (SELECT h.actor_rol FROM historial_estado h WHERE h.reporte_id = r.id) AS actor_rol
                        FROM reporte r LEFT JOIN zona z ON z.id = r.zona_id WHERE r.radicado = :r
                        """).param("r", radicado).query().singleRow();
        assertThat(fila.get("luminaria_id")).isNull();
        assertThat(fila.get("zona")).isEqualTo("C19");
        assertThat(fila.get("prioridad")).isEqualTo("EMERGENCIA");
        assertThat(fila.get("estado")).isEqualTo("RECIBIDO");
        assertThat(fila.get("actor_rol")).isEqualTo("CIUDADANO");
    }

    @Test
    void radicadoDesconocidoOMalFormadoResponde404() throws Exception {
        mvc.perform(get("/reportes/{radicado}", "AP-2026-ZZZZZZ"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("RADICADO_DESCONOCIDO"));
        mvc.perform(get("/reportes/{radicado}", "no-es-un-radicado"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("RADICADO_DESCONOCIDO"));
    }

    // ---------- Prioridad, reincidencia y eventos ----------

    @Test
    void elQuintoVinculadoSubeElPrincipalAAltaYLosEventosSalenEnOrden() throws Exception {
        String principal = radicadoDe(registrar(cuerpo("LUM-0383-A", "luminaria_confirmada", "MOVIL", "APAGADA")));
        for (int i = 0; i < 5; i++) {
            registrar(cuerpo("LUM-0383-A", "luminaria_confirmada", "WEB", "APAGADA"))
                    .andExpect(jsonPath("$.tipo").value("VINCULADO"));
        }
        var fila = jdbc.sql("SELECT id, prioridad, version FROM reporte WHERE radicado = :r")
                .param("r", principal).query().singleRow();
        assertThat(fila.get("prioridad")).isEqualTo("ALTA");
        assertThat(fila.get("version")).isEqualTo(1);

        while (publicador.publicarPendientes() > 0) {
            // publica todo lo pendiente, en lotes
        }
        Integer pendientes = jdbc.sql("SELECT count(*) FROM outbox WHERE publicado_en IS NULL")
                .query(Integer.class).single();
        assertThat(pendientes).isZero();

        List<MapRecord<String, Object, Object>> mensajes = redis.opsForStream().range("eventos.reportes", Range.unbounded());
        assertThat(mensajes).isNotEmpty();
        MapRecord<String, Object, Object> ultimo = mensajes.get(mensajes.size() - 1);
        MapRecord<String, Object, Object> penultimo = mensajes.get(mensajes.size() - 2);
        assertThat(penultimo.getValue().get("tipo")).isEqualTo("ReporteRegistrado");
        assertThat(ultimo.getValue().get("tipo")).isEqualTo("ReportePriorizado");

        JsonNode sobre = json.readTree((String) ultimo.getValue().get("sobre"));
        assertThat(sobre.get("entidad_id").asLong()).isEqualTo(((Number) fila.get("id")).longValue());
        assertThat(sobre.get("version_entidad").asInt()).isEqualTo(1);
        assertThat(sobre.get("payload").get("prioridad").asText()).isEqualTo("ALTA");
        assertThat(sobre.get("payload").get("motivo").asText()).isEqualTo("CINCO_O_MAS_VINCULADOS");
        assertThat(sobre.get("event_id").asText()).isNotBlank();
    }

    @Test
    void unaFallaEnUnaLuminariaCerradaHace10DiasEsReincidenciaAlta() throws Exception {
        String anterior = radicadoDe(registrar(cuerpo("LUM-0385-A", "luminaria_confirmada", "MOVIL", "APAGADA")));
        Long idAnterior = jdbc.sql("SELECT id FROM reporte WHERE radicado = :r")
                .param("r", anterior).query(Long.class).single();
        // Simula el cierre que hace ms-reportes al recibir CierreAprobado de ms-operaciones.
        jdbc.sql("UPDATE reporte SET estado = 'CERRADO' WHERE id = :id").param("id", idAnterior).update();
        jdbc.sql("""
                        INSERT INTO historial_estado (reporte_id, estado_anterior, estado_nuevo, actor_id, actor_rol, ocurrido_en)
                        VALUES (:id, 'REPARADO', 'CERRADO', 'aud-1', 'AUDITOR', :cuando)
                        """)
                .param("id", idAnterior)
                .param("cuando", OffsetDateTime.ofInstant(Instant.now().minus(10, ChronoUnit.DAYS), ZoneOffset.UTC))
                .update();

        String nuevo = radicadoDe(registrar(cuerpo("LUM-0385-A", "luminaria_confirmada", "MOVIL", "INTERMITENTE"))
                .andExpect(jsonPath("$.tipo").value("PRINCIPAL")));
        var fila = jdbc.sql("SELECT reincidencia_de, prioridad FROM reporte WHERE radicado = :r")
                .param("r", nuevo).query().singleRow();
        assertThat(((Number) fila.get("reincidencia_de")).longValue()).isEqualTo(idAnterior);
        assertThat(fila.get("prioridad")).isEqualTo("ALTA");
    }

    // ---------- Idempotencia ----------

    @Test
    void unReintentoConLaMismaClaveDevuelveElMismoRadicado() throws Exception {
        UUID clave = UUID.randomUUID();
        String cuerpo = cuerpo("LUM-0382-A", "luminaria_confirmada", "MOVIL", "APAGADA");
        String primero = radicadoDe(registrar(cuerpo, clave).andExpect(status().isCreated()));
        String segundo = radicadoDe(registrar(cuerpo, clave).andExpect(status().isCreated()));
        assertThat(segundo).isEqualTo(primero);

        Integer reportes = jdbc.sql("""
                        SELECT count(*) FROM reporte r JOIN luminaria l ON l.id = r.luminaria_id
                        WHERE l.codigo = 'LUM-0382-A'
                        """).query(Integer.class).single();
        assertThat(reportes).isEqualTo(1);

        String otroCuerpo = cuerpo("LUM-0382-A", "luminaria_confirmada", "MOVIL", "INTERMITENTE");
        registrar(otroCuerpo, clave)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("IDEMPOTENCIA_CONFLICTO"));
    }

    // ---------- Validaciones y autorización ----------

    @Test
    void rechazaDatosInvalidos() throws Exception {
        registrar(cuerpo(null, "luminaria_confirmada", "MOVIL", "APAGADA"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"))
                .andExpect(jsonPath("$.detalle").value("luminaria_codigo"));
        registrar(cuerpo("LUM-NO-EXISTE", "luminaria_confirmada", "MOVIL", "APAGADA"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("LUMINARIA_DESCONOCIDA"));
        registrar(cuerpo("LUM-0390-A", "quizas", "MOVIL", "APAGADA"))
                .andExpect(status().isBadRequest());
        registrar(cuerpo("LUM-0390-A", "luminaria_confirmada", "MOVIL", "NO_EXISTE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("DATOS_INVALIDOS"));
        registrar("""
                {"ubicacion": {"lat": 120, "lon": -76.5}, "tipo_falla": "APAGADA", "canal": "WEB", "eleccion": "no_se"}
                """).andExpect(status().isBadRequest());
        registrar("""
                {"ubicacion": {"lat": 3.45, "lon": -76.53}, "tipo_falla": "APAGADA", "canal": "WEB",
                 "eleccion": "luminaria_confirmada", "luminaria_codigo": "LUM-0390-A",
                 "contacto": {"correo": "vecina@example.com", "acepta_aviso_privacidad": false}}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("PRIVACIDAD_NO_ACEPTADA"));
    }

    @Test
    void elCanalAsistidoExigeUnOperador() throws Exception {
        String telefonico = cuerpo("LUM-0390-A", "luminaria_confirmada", "TELEFONO", "APAGADA");
        registrar(telefonico)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ROL_NO_AUTORIZADO"));
        mvc.perform(conIdentidad(post("/reportes"), "tec-1", "TECNICO").contentType(MediaType.APPLICATION_JSON)
                        .content(telefonico))
                .andExpect(status().isForbidden());
        mvc.perform(conIdentidad(post("/reportes"), "op-7", "OPERADOR").contentType(MediaType.APPLICATION_JSON)
                        .content(telefonico))
                .andExpect(status().isCreated());

        String creadoPor = jdbc.sql("""
                        SELECT r.creado_por FROM reporte r JOIN luminaria l ON l.id = r.luminaria_id
                        WHERE l.codigo = 'LUM-0390-A' AND r.tipo = 'PRINCIPAL'
                        """).query(String.class).single();
        assertThat(creadoPor).isEqualTo("op-7");
    }

    @Test
    void unaSolaCabeceraDeIdentidadEsUnError() throws Exception {
        mvc.perform(post("/reportes").header("X-Usuario-Id", "op-7").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("LUM-0391-A", "luminaria_confirmada", "MOVIL", "APAGADA")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("IDENTIDAD_AUSENTE"));
    }

    // ---------- Luminarias cercanas ----------

    @Test
    void lasCercanasMarcanElPrincipalPeroSoloMuestranElRadicadoConSesion() throws Exception {
        String radicado = radicadoDe(registrar(cuerpo("LUM-0384-A", "luminaria_confirmada", "MOVIL", "APAGADA")));

        mvc.perform(get("/luminarias/cercanas").param("lat", "3.43800").param("lon", "-76.52250"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].luminaria_codigo").value("LUM-0384-A"))
                .andExpect(jsonPath("$[0].poste_codigo").value("P-0384"))
                .andExpect(jsonPath("$[0].tiene_principal_activo").value(true))
                .andExpect(jsonPath("$[0].radicado_principal").doesNotExist())
                .andExpect(jsonPath("$[0].distancia_m").value(0.0));

        mvc.perform(conIdentidad(get("/luminarias/cercanas"), "op-7", "OPERADOR")
                        .param("lat", "3.43800").param("lon", "-76.52250"))
                .andExpect(jsonPath("$[0].radicado_principal").value(radicado));
    }

    @Test
    void lasCercanasIncluyenSoloLoQueEstaA30MetrosOMenos() throws Exception {
        // Desde P-0381: P-0381 (2 luminarias), P-0382 a 17 m y P-0383 a 20 m; P-0384 está a 89 m.
        mvc.perform(get("/luminarias/cercanas").param("lat", "3.43720").param("lon", "-76.52250"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].poste_codigo").value("P-0381"))
                .andExpect(jsonPath("$[3].poste_codigo").value("P-0383"));
        mvc.perform(get("/luminarias/cercanas").param("lat", "95").param("lon", "0"))
                .andExpect(status().isBadRequest());
    }

    // ---------- Foto de referencia ----------

    @Test
    void laFotoDeReferenciaSeConfirmaAlRegistrar() throws Exception {
        String pendiente = "pendientes/referencias/0b9c6f0e-1a2b-4c3d-8e9f-001122334455.jpg";
        when(fotos.confirmarReferencia(pendiente)).thenReturn("referencias/0b9c6f0e-1a2b-4c3d-8e9f-001122334455.jpg");
        String radicado = radicadoDe(registrar("""
                {"ubicacion": {"lat": 3.4372, "lon": -76.5225}, "tipo_falla": "APAGADA", "canal": "MOVIL",
                 "eleccion": "luminaria_confirmada", "luminaria_codigo": "LUM-0381-B",
                 "foto_referencia_clave": "%s"}
                """.formatted(pendiente)).andExpect(status().isCreated()));
        String clave = jdbc.sql("SELECT clave_foto_referencia FROM reporte WHERE radicado = :r")
                .param("r", radicado).query(String.class).single();
        assertThat(clave).isEqualTo("referencias/0b9c6f0e-1a2b-4c3d-8e9f-001122334455.jpg");
    }

    @Test
    void laUrlDeFotoSoloAceptaImagenes() throws Exception {
        when(fotos.firmarSubidaReferencia(anyString(), anyString())).thenReturn(new AlmacenFotos.UrlSubida(
                "pendientes/referencias/abc.jpg", "http://localhost:8333/firmada", Instant.now()));
        String sha = "a".repeat(64);
        mvc.perform(post("/reportes/fotos/url").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo_contenido\": \"image/jpeg\", \"sha256\": \"" + sha + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clave").value("pendientes/referencias/abc.jpg"))
                .andExpect(jsonPath("$.url_subida").value("http://localhost:8333/firmada"));
        mvc.perform(post("/reportes/fotos/url").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo_contenido\": \"application/pdf\", \"sha256\": \"" + sha + "\"}"))
                .andExpect(status().isBadRequest());
    }

    // ---------- Salud ----------

    @Test
    void pingYHealth() throws Exception {
        mvc.perform(get("/ping")).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("ok"));
        // S3 está simulado y responde "no disponible": el servicio queda degradado (503).
        mvc.perform(get("/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.estado").value("degradado"))
                .andExpect(jsonPath("$.dependencias['db-reportes']").value("ok"))
                .andExpect(jsonPath("$.dependencias['redis-eventos']").value("ok"))
                .andExpect(jsonPath("$.dependencias.s3").value("falla"));
    }

    // ---------- Ayudas ----------

    private static String cuerpo(String luminaria, String eleccion, String canal, String tipoFalla) {
        String lum = luminaria == null ? "" : ", \"luminaria_codigo\": \"" + luminaria + "\"";
        return """
                {"ubicacion": {"lat": 3.4372, "lon": -76.5225}, "tipo_falla": "%s", "canal": "%s",
                 "eleccion": "%s"%s}
                """.formatted(tipoFalla, canal, eleccion, lum);
    }

    private ResultActions registrar(String cuerpo) throws Exception {
        return mvc.perform(post("/reportes").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private ResultActions registrar(String cuerpo, UUID clave) throws Exception {
        return mvc.perform(post("/reportes").header("Idempotency-Key", clave.toString())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private static MockHttpServletRequestBuilder conIdentidad(MockHttpServletRequestBuilder b, String usuario,
                                                              String rol) {
        return b.header("X-Usuario-Id", usuario).header("X-Usuario-Rol", rol)
                .header("X-Correlation-Id", UUID.randomUUID().toString());
    }

    private String radicadoDe(ResultActions resultado) throws Exception {
        String respuesta = resultado.andReturn().getResponse().getContentAsString();
        return json.readTree(respuesta).get("radicado").asText();
    }
}
