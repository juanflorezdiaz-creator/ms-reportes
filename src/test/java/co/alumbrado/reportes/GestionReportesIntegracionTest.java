package co.alumbrado.reportes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.alumbrado.reportes.aplicacion.AlmacenFotos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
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
 * Consola del operador y del supervisor (Actions 2 a 6 y 17, Queries 2, 4 y 5, lote y zonas) contra PostGIS y Redis
 * reales. Cada prueba usa luminarias distintas del catálogo de prueba, porque comparten la base.
 */
@SpringBootTest(properties = {
        "spring.flyway.locations=classpath:db/migration,classpath:db/datos-prueba",
        "eventos.publicador.activo=false",
        "eventos.consumo.activo=false"
})
@AutoConfigureMockMvc
@Testcontainers
class GestionReportesIntegracionTest {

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
    ObjectMapper json;

    // ---------- Action 5: anular ----------

    @Test
    void anularUnPrincipalAnulaSusVinculados() throws Exception {
        String principal = registrar("LUM-0381-A", "APAGADA");
        String v1 = registrar("LUM-0381-A", "APAGADA");
        String v2 = registrar("LUM-0381-A", "INTERMITENTE");

        mvc.perform(como(post("/reportes/{r}/anular", principal), "op-1", "OPERADOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\": \"REPORTE_FALSO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ANULADO"))
                .andExpect(jsonPath("$.motivo").value("REPORTE_FALSO"))
                .andExpect(jsonPath("$.vinculados_anulados.length()").value(2))
                .andExpect(jsonPath("$.radicado_promovido").value(nullValue()));

        mvc.perform(get("/reportes/{r}", v2)).andExpect(jsonPath("$.estado").value("ANULADO"));
        JsonNode evento = ultimoEvento(principal);
        assertThat(evento.get("tipo").asText()).isEqualTo("ReporteAnulado");
        assertThat(evento.get("payload").get("vinculados_ids")).hasSize(2);
        assertThat(evento.get("actor_id").asText()).isEqualTo("op-1");

        // Ya está ANULADO; y un vinculado no se anula directamente.
        mvc.perform(como(post("/reportes/{r}/anular", principal), "op-1", "OPERADOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\": \"REPORTE_FALSO\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("ESTADO_INCOMPATIBLE"));
        mvc.perform(como(post("/reportes/{r}/anular", v1), "op-1", "OPERADOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\": \"REPORTE_FALSO\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("TIPO_INCOMPATIBLE"));
        // Sin sesión o con un rol que no anula.
        mvc.perform(post("/reportes/{r}/anular", principal).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\": \"REPORTE_FALSO\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void alAnularSePuedePromoverUnVinculado() throws Exception {
        String principal = registrar("LUM-0382-A", "APAGADA");
        String promovido = registrar("LUM-0382-A", "APAGADA");
        String otro = registrar("LUM-0382-A", "APAGADA");

        mvc.perform(como(post("/reportes/{r}/anular", principal), "sup-1", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\": \"REPORTE_FALSO\", \"radicado_a_promover\": \"" + promovido + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vinculados_anulados.length()").value(0))
                .andExpect(jsonPath("$.radicado_promovido").value(promovido));

        var fila = jdbc.sql("""
                        SELECT r.tipo, r.estado, l.codigo AS luminaria FROM reporte r
                        LEFT JOIN luminaria l ON l.id = r.luminaria_id WHERE r.radicado = :r
                        """).param("r", promovido).query().singleRow();
        assertThat(fila.get("tipo")).isEqualTo("PRINCIPAL");
        assertThat(fila.get("estado")).isEqualTo("RECIBIDO");
        assertThat(fila.get("luminaria")).isEqualTo("LUM-0382-A");
        Long principalDelOtro = jdbc.sql("SELECT principal_id FROM reporte WHERE radicado = :r")
                .param("r", otro).query(Long.class).single();
        assertThat(principalDelOtro).isEqualTo(idDe(promovido));

        // ms-operaciones agrega el promovido con el radicado de ReporteDesvinculado y lo completa con el poste.
        assertThat(tipos(promovido)).contains("ReporteDesvinculado", "LuminariaIdentificada");
        JsonNode desvinculado = evento(promovido, "ReporteDesvinculado");
        assertThat(desvinculado.get("payload").get("radicado").asText()).isEqualTo(promovido);
        assertThat(desvinculado.get("payload").get("vence_en").asText()).isNotBlank();
        assertThat(tipos(otro)).contains("ReporteVinculado");

        // Promover un radicado que no es vinculado suyo.
        String ajeno = registrar("LUM-0390-A", "APAGADA");
        mvc.perform(como(post("/reportes/{r}/anular", promovido), "sup-1", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\": \"REPORTE_FALSO\", \"radicado_a_promover\": \"" + ajeno + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("PROMOCION_INVALIDA"));
    }

    // ---------- Actions 3, 4 y 2: desvincular, identificar y vincular ----------

    @Test
    void desvincularIdentificarYVolverAVincular() throws Exception {
        String principal = registrar("LUM-0383-A", "APAGADA");
        String separado = registrar("LUM-0383-A", "APAGADA");

        mvc.perform(como(post("/reportes/{r}/desvincular", separado), "op-1", "OPERADOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.radicado").value(separado))
                .andExpect(jsonPath("$.estado").value("RECIBIDO"));
        JsonNode evento = evento(separado, "ReporteDesvinculado");
        assertThat(evento.get("payload").get("radicado").asText()).isEqualTo(separado);
        assertThat(evento.get("payload").get("principal_anterior_id").asLong()).isEqualTo(idDe(principal));
        assertThat(evento.get("payload").get("prioridad").asText()).isEqualTo("NORMAL");

        // Queda en la bandeja del operador.
        mvc.perform(como(get("/reportes/sin-luminaria"), "op-1", "OPERADOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].radicado", hasItem(separado)));

        // Su luminaria ya tiene un principal activo: 409 con el radicado para confirmar la vinculación.
        mvc.perform(como(put("/reportes/{r}/luminaria", separado), "op-1", "OPERADOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"luminaria_codigo\": \"LUM-0383-A\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("LUMINARIA_CON_PRINCIPAL_ACTIVO"))
                .andExpect(jsonPath("$.radicado_principal").value(principal));

        mvc.perform(como(post("/reportes/{r}/vincular", separado), "op-1", "OPERADOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"radicado_principal\": \"" + principal + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.radicado").value(separado))
                .andExpect(jsonPath("$.radicado_principal").value(principal));
        assertThat(jdbc.sql("SELECT tipo FROM reporte WHERE radicado = :r").param("r", separado)
                .query(String.class).single()).isEqualTo("VINCULADO");
        assertThat(tipos(separado)).contains("ReporteVinculado");

        // Desvincular un principal, o vincularse consigo mismo.
        mvc.perform(como(post("/reportes/{r}/desvincular", principal), "op-1", "OPERADOR"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("NO_VINCULADO"));
        mvc.perform(como(post("/reportes/{r}/vincular", principal), "op-1", "OPERADOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"radicado_principal\": \"" + principal + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("VINCULO_CONSIGO_MISMO"));
    }

    @Test
    void identificarLaLuminariaDeUnReporteSinElla() throws Exception {
        String radicado = sinLuminaria();
        mvc.perform(como(put("/reportes/{r}/luminaria", radicado), "op-1", "OPERADOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"luminaria_codigo\": \"LUM-0384-A\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.luminaria_codigo").value("LUM-0384-A"));
        JsonNode evento = evento(radicado, "LuminariaIdentificada");
        assertThat(evento.get("payload").get("poste_codigo").asText()).isEqualTo("P-0384");
        assertThat(evento.get("payload").get("poste_ubicacion").get("lat").asDouble()).isEqualTo(3.438);

        mvc.perform(como(put("/reportes/{r}/luminaria", radicado), "op-1", "OPERADOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"luminaria_codigo\": \"LUM-NO-EXISTE\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("LUMINARIA_DESCONOCIDA"));
    }

    // ---------- Action 6: reclasificar ----------

    @Test
    void elSupervisorReclasificaLaPrioridad() throws Exception {
        String radicado = registrar("LUM-0391-A", "APAGADA");
        mvc.perform(como(put("/reportes/{r}/prioridad", radicado), "sup-1", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prioridad\": \"ALTA\", \"motivo\": \"Frente a un colegio\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prioridad").value("ALTA"))
                .andExpect(jsonPath("$.vence_en").isNotEmpty());
        JsonNode evento = ultimoEvento(radicado);
        assertThat(evento.get("tipo").asText()).isEqualTo("ReportePriorizado");
        assertThat(evento.get("payload").get("motivo").asText()).isEqualTo("Frente a un colegio");

        mvc.perform(como(put("/reportes/{r}/prioridad", radicado), "op-1", "OPERADOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prioridad\": \"NORMAL\", \"motivo\": \"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ROL_NO_AUTORIZADO"));
        mvc.perform(como(put("/reportes/{r}/prioridad", radicado), "sup-1", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"prioridad\": \"ALTA\"}"))
                .andExpect(status().isBadRequest());
    }

    // ---------- Queries 4, lote y zonas ----------

    @Test
    void filtrarLoteYZonas() throws Exception {
        String a = sinLuminaria();
        String b = sinLuminaria();

        mvc.perform(como(get("/reportes"), "op-1", "OPERADOR")
                        .param("zona", "C19").param("estado", "RECIBIDO").param("tipo", "PRINCIPAL")
                        .param("tamano", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagina").value(1))
                .andExpect(jsonPath("$.elementos[*].radicado", hasItem(a)));
        mvc.perform(como(get("/reportes"), "op-1", "OPERADOR").param("zona", "NO-EXISTE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("ZONA_DESCONOCIDA"));
        mvc.perform(como(get("/reportes"), "op-1", "OPERADOR").param("tamano", "500"))
                .andExpect(status().isBadRequest());
        mvc.perform(como(get("/reportes"), "op-1", "OPERADOR").param("estado", "NO_EXISTE"))
                .andExpect(status().isBadRequest());

        // El lote conserva el orden pedido y omite los desconocidos.
        mvc.perform(como(get("/reportes/lote"), "tec-1", "TECNICO")
                        .param("radicados", b + ",AP-2026-ZZZZZZ," + a))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].radicado").value(b))
                .andExpect(jsonPath("$[1].radicado").value(a))
                .andExpect(jsonPath("$[0].zona").value("C19"))
                .andExpect(jsonPath("$[0].cantidad_vinculados").value(0));

        mvc.perform(como(get("/zonas"), "sup-1", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].codigo").value("C02"))
                .andExpect(jsonPath("$[0].id").isNumber())
                .andExpect(jsonPath("$[*].codigo", hasItem("C19")));
        mvc.perform(get("/zonas")).andExpect(status().isForbidden());
    }

    // ---------- Query 2: buscar por referencia ----------

    @Test
    void buscarPorDireccionBarrioOCruce() throws Exception {
        mvc.perform(como(get("/luminarias/buscar"), "op-1", "OPERADOR").param("direccion", "Cl 6 # 38-15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].luminaria_codigo").value("LUM-0384-A"))
                .andExpect(jsonPath("$[0].direccion").value("Calle 6 # 38-15"));
        mvc.perform(como(get("/luminarias/buscar"), "op-1", "OPERADOR").param("barrio", "granada"))
                .andExpect(jsonPath("$.length()").value(2));
        // Calle 5 a la altura de la carrera 38: P-0381 (2 luminarias) y P-0382; P-0383 está en la 37.
        mvc.perform(como(get("/luminarias/buscar"), "op-1", "OPERADOR").param("cruce", "Calle 5 con Carrera 38"))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].poste_codigo").value("P-0381"));
        mvc.perform(como(get("/luminarias/buscar"), "op-1", "OPERADOR")
                        .param("direccion", "Calle 6").param("barrio", "Granada"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/luminarias/buscar").param("barrio", "granada")).andExpect(status().isForbidden());
    }

    // ---------- Action 17: importar el catálogo ----------

    @Test
    void importarPostesYZonas() throws Exception {
        String csv = """
                poste_codigo,lat,lon,direccion,barrio,zona_codigo,luminaria_codigo,tipo,activa
                P-9001,3.4400,-76.5200,"Calle 9 # 40-10",El Lido,C19,LUM-9001-A,LED,true
                P-9001,3.4400,-76.5200,"Calle 9 # 40-10",El Lido,C19,LUM-9001-B,sodio,
                P-0385,3.43900,-76.52300,"Calle 8 # 38-02",San Fernando,C19,LUM-0385-A,LED,si
                """;
        importar("POSTES_LUMINARIAS_CSV", csv, "admin-1", "ADMINISTRADOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creados").value(3))
                .andExpect(jsonPath("$.actualizados").value(2));
        assertThat(jdbc.sql("SELECT tipo FROM luminaria WHERE codigo = 'LUM-9001-B'").query(String.class).single())
                .isEqualTo("SODIO");

        String malo = """
                poste_codigo,lat,lon,zona_codigo,luminaria_codigo,tipo
                P-9002,3.44,-76.52,C19,LUM-9002-A,LED
                P-9003,95,-76.52,C19,LUM-9003-A,LED
                """;
        importar("POSTES_LUMINARIAS_CSV", malo, "admin-1", "ADMINISTRADOR")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("IMPORTACION_INVALIDA"))
                .andExpect(jsonPath("$.detalle").value("fila 3"));
        // Todo o nada: la fila 2 válida tampoco se guardó.
        assertThat(jdbc.sql("SELECT count(*) FROM poste WHERE codigo = 'P-9002'").query(Integer.class).single())
                .isZero();

        String geojson = """
                {"type": "FeatureCollection", "features": [
                  {"type": "Feature", "properties": {"codigo": "C03", "nombre": "Comuna 3"},
                   "geometry": {"type": "Polygon", "coordinates": [[[-76.540, 3.465], [-76.515, 3.465],
                     [-76.515, 3.485], [-76.540, 3.485], [-76.540, 3.465]]]}}]}
                """;
        importar("ZONAS_GEOJSON", geojson, "admin-1", "ADMINISTRADOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creados").value(1));
        String punto = """
                {"type": "FeatureCollection", "features": [
                  {"type": "Feature", "properties": {"codigo": "C04", "nombre": "Comuna 4"},
                   "geometry": {"type": "Point", "coordinates": [-76.5, 3.4]}}]}
                """;
        importar("ZONAS_GEOJSON", punto, "admin-1", "ADMINISTRADOR")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detalle").value("feature 1"));

        importar("ZONAS_GEOJSON", geojson, "op-1", "OPERADOR").andExpect(status().isForbidden());
    }

    // ---------- Ayudas ----------

    private String registrar(String luminaria, String tipoFalla) throws Exception {
        return radicadoDe(mvc.perform(post("/reportes").contentType(MediaType.APPLICATION_JSON).content("""
                {"ubicacion": {"lat": 3.4372, "lon": -76.5225}, "tipo_falla": "%s", "canal": "MOVIL",
                 "eleccion": "luminaria_confirmada", "luminaria_codigo": "%s"}
                """.formatted(tipoFalla, luminaria))).andExpect(status().isCreated()));
    }

    private String sinLuminaria() throws Exception {
        return radicadoDe(mvc.perform(post("/reportes").contentType(MediaType.APPLICATION_JSON).content("""
                {"ubicacion": {"lat": 3.4300, "lon": -76.5300}, "tipo_falla": "APAGADA", "canal": "WEB",
                 "eleccion": "no_se", "descripcion": "Frente a la panadería"}
                """)).andExpect(status().isCreated()));
    }

    private ResultActions importar(String tipo, String contenido, String usuario, String rol) throws Exception {
        MockMultipartFile archivo = new MockMultipartFile("archivo", "catalogo", "text/plain",
                contenido.getBytes(StandardCharsets.UTF_8));
        return mvc.perform(como(multipart("/catalogo/importaciones").file(archivo).param("tipo", tipo), usuario, rol));
    }

    private static MockHttpServletRequestBuilder como(MockHttpServletRequestBuilder b, String usuario, String rol) {
        return b.header("X-Usuario-Id", usuario).header("X-Usuario-Rol", rol)
                .header("X-Correlation-Id", UUID.randomUUID().toString());
    }

    private String radicadoDe(ResultActions resultado) throws Exception {
        return json.readTree(resultado.andReturn().getResponse().getContentAsString()).get("radicado").asText();
    }

    private long idDe(String radicado) {
        return jdbc.sql("SELECT id FROM reporte WHERE radicado = :r").param("r", radicado).query(Long.class).single();
    }

    private JsonNode ultimoEvento(String radicado) throws Exception {
        return json.readTree(jdbc.sql("""
                        SELECT sobre::text FROM outbox WHERE entidad_id = :id ORDER BY secuencia DESC LIMIT 1
                        """).param("id", idDe(radicado)).query(String.class).single());
    }

    private JsonNode evento(String radicado, String tipo) throws Exception {
        return json.readTree(jdbc.sql("""
                        SELECT sobre::text FROM outbox WHERE entidad_id = :id AND tipo = :tipo
                        ORDER BY secuencia DESC LIMIT 1
                        """).param("id", idDe(radicado)).param("tipo", tipo).query(String.class).single());
    }

    private java.util.List<String> tipos(String radicado) {
        return jdbc.sql("SELECT tipo FROM outbox WHERE entidad_id = :id ORDER BY secuencia")
                .param("id", idDe(radicado)).query(String.class).list();
    }
}
