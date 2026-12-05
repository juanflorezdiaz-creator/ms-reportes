package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio.LuminariaBloqueada;
import co.alumbrado.reportes.aplicacion.IdempotenciaRepositorio.RespuestaGuardada;
import co.alumbrado.reportes.aplicacion.ReporteRepositorio.NuevoReporte;
import co.alumbrado.reportes.dominio.CambioPrioridad;
import co.alumbrado.reportes.dominio.CierreAnterior;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.PlanRegistro;
import co.alumbrado.reportes.dominio.PrincipalActivo;
import co.alumbrado.reportes.dominio.Radicado;
import co.alumbrado.reportes.dominio.ReglasRegistro;
import co.alumbrado.reportes.dominio.Rol;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 1: registrar una falla (JS 1.1 y JS 2.1). El reporte siempre se guarda y siempre recibe su propio
 * radicado; las reglas del dominio deciden si queda PRINCIPAL o VINCULADO. El reporte, su historial y sus
 * eventos se guardan en una sola transacción (outbox, ADR-0009).
 */
@Service
public class RegistrarFalla {

    static final String OPERACION = "registrarFalla";
    static final String MOTIVO_REINCIDENCIA = "REINCIDENCIA";
    private static final int INTENTOS_RADICADO = 5;

    private final CatalogoRepositorio catalogo;
    private final ReporteRepositorio reportes;
    private final IdempotenciaRepositorio idempotencia;
    private final RegistroEventos eventos;
    private final AlmacenFotos fotos;
    private final ObjectMapper json;
    private final Clock reloj;
    private final RandomGenerator azar;

    public RegistrarFalla(CatalogoRepositorio catalogo, ReporteRepositorio reportes,
                          IdempotenciaRepositorio idempotencia, RegistroEventos eventos, AlmacenFotos fotos,
                          ObjectMapper json, Clock reloj, RandomGenerator azar) {
        this.catalogo = catalogo;
        this.reportes = reportes;
        this.idempotencia = idempotencia;
        this.eventos = eventos;
        this.fotos = fotos;
        this.json = json;
        this.reloj = reloj;
        this.azar = azar;
    }

    /**
     * @param claveIdempotencia Idempotency-Key opcional. Con la misma clave y los mismos datos devuelve el mismo
     *                          radicado; con la misma clave y otros datos responde 409.
     */
    @Transactional
    public ResultadoRegistro ejecutar(SolicitudRegistro solicitud, Identidad identidad, UUID claveIdempotencia) {
        autorizar(solicitud, identidad);
        String huella = huella(solicitud);
        if (claveIdempotencia != null) {
            Optional<RespuestaGuardada> previa = idempotencia.buscar(claveIdempotencia, OPERACION);
            if (previa.isPresent()) {
                if (!previa.get().huella().equals(huella)) {
                    throw ErrorDeNegocio.conflicto("IDEMPOTENCIA_CONFLICTO",
                            "La Idempotency-Key ya se usó con otros datos.", claveIdempotencia.toString());
                }
                return leer(previa.get().cuerpo());
            }
        }
        ResultadoRegistro resultado = registrar(solicitud, identidad);
        if (claveIdempotencia != null) {
            idempotencia.guardar(claveIdempotencia, OPERACION, huella, 201, escribir(resultado));
        }
        return resultado;
    }

    private ResultadoRegistro registrar(SolicitudRegistro s, Identidad identidad) {
        Instant ahora = reloj.instant();
        validarContacto(s.contacto());

        LuminariaBloqueada luminaria = null;
        if (s.eleccion().exigeLuminaria()) {
            if (s.luminariaCodigo() == null || s.luminariaCodigo().isBlank()) {
                throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                        "Indique el código de la luminaria que confirmó la persona.", "luminaria_codigo");
            }
            luminaria = catalogo.bloquearLuminaria(s.luminariaCodigo().trim())
                    .orElseThrow(() -> ErrorDeNegocio.datosInvalidos("LUMINARIA_DESCONOCIDA",
                            "La luminaria no existe en el catálogo o no está activa.", s.luminariaCodigo()));
        }

        Optional<PrincipalActivo> principal = luminaria == null
                ? Optional.empty() : reportes.principalActivoDe(luminaria.id());
        Optional<CierreAnterior> cierre = luminaria == null || principal.isPresent()
                ? Optional.empty() : reportes.ultimoCierreDe(luminaria.id());
        PlanRegistro plan = ReglasRegistro.planificar(s.eleccion(), s.tipoFalla(), principal, cierre, ahora);

        Integer zonaId = luminaria != null ? Integer.valueOf(luminaria.zonaId())
                : catalogo.zonaDelPunto(s.lat(), s.lon()).orElse(null);
        String claveFoto = s.fotoReferenciaClave() == null || s.fotoReferenciaClave().isBlank()
                ? null : fotos.confirmarReferencia(s.fotoReferenciaClave());
        Radicado radicado = nuevoRadicado(ahora);

        long id = reportes.insertar(new NuevoReporte(
                radicado,
                plan.tipo(),
                plan.esVinculado() ? plan.principal().id() : null,
                luminaria == null ? null : luminaria.id(),
                s.lat(),
                s.lon(),
                zonaId,
                s.tipoFalla(),
                vacioANulo(s.descripcion()),
                s.canal(),
                plan.prioridad(),
                plan.venceEn(),
                plan.esVinculado() ? null : EstadoReporte.RECIBIDO,
                plan.reincidenciaDe(),
                claveFoto,
                identidad.tieneSesion() ? identidad.usuarioId() : null,
                ahora));

        if (s.contacto() != null) {
            SolicitudRegistro.Contacto c = s.contacto();
            reportes.insertarContacto(id, vacioANulo(c.telefono()), vacioANulo(c.correo()), c.aceptaAvisos(), ahora);
        }
        if (!plan.esVinculado()) {
            reportes.insertarHistorial(id, null, EstadoReporte.RECIBIDO,
                    plan.esReincidencia() ? MOTIVO_REINCIDENCIA : null, identidad, ahora);
        }
        eventos.registrar("ReporteRegistrado", id, 0, ahora, identidad,
                payloadRegistrado(id, radicado, plan, luminaria, zonaId, s));

        if (plan.cambioPrincipal().isPresent()) {
            PrincipalActivo p = plan.principal();
            CambioPrioridad cambio = plan.cambioPrincipal().get();
            int version = reportes.actualizarPrioridad(p.id(), cambio.nueva(), cambio.venceEn(), p.version());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("reporte_id", p.id());
            payload.put("prioridad", cambio.nueva().name());
            payload.put("motivo", cambio.motivo());
            payload.put("vence_en", Fechas.iso(cambio.venceEn()));
            eventos.registrar("ReportePriorizado", p.id(), version, ahora, identidad, payload);
        }
        return new ResultadoRegistro(radicado.valor(), plan.tipo());
    }

    /** El canal asistido (teléfono o presencial) lo usa solo un operador; el ciudadano reporta sin cuenta. */
    private static void autorizar(SolicitudRegistro s, Identidad identidad) {
        if (identidad.tieneSesion() && !identidad.es(Rol.OPERADOR) && !identidad.es(Rol.CIUDADANO)) {
            throw ErrorDeNegocio.noAutorizado("ROL_NO_AUTORIZADO", "Este rol no registra reportes.");
        }
        if (s.canal().esAsistido() && !identidad.es(Rol.OPERADOR)) {
            throw ErrorDeNegocio.noAutorizado("ROL_NO_AUTORIZADO",
                    "Los canales TELEFONO y PRESENCIAL los registra un operador con sesión.");
        }
    }

    /** Ley 1581: sin aceptación del aviso de privacidad no se guarda el contacto. */
    private static void validarContacto(SolicitudRegistro.Contacto c) {
        if (c == null) {
            return;
        }
        if (!c.aceptaAvisoPrivacidad()) {
            throw ErrorDeNegocio.datosInvalidos("PRIVACIDAD_NO_ACEPTADA",
                    "Para guardar el contacto hay que aceptar el aviso de privacidad.", "contacto.acepta_aviso_privacidad");
        }
        if (vacioANulo(c.telefono()) == null && vacioANulo(c.correo()) == null) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "El contacto necesita un teléfono o un correo.", "contacto");
        }
    }

    private Radicado nuevoRadicado(Instant ahora) {
        int anio = LocalDate.ofInstant(ahora, Fechas.ZONA).getYear();
        for (int i = 0; i < INTENTOS_RADICADO; i++) {
            Radicado candidato = Radicado.generar(anio, azar);
            if (!reportes.existeRadicado(candidato)) {
                return candidato;
            }
        }
        throw new IllegalStateException("No se pudo generar un radicado libre");
    }

    private static Map<String, Object> payloadRegistrado(long id, Radicado radicado, PlanRegistro plan,
                                                         LuminariaBloqueada luminaria, Integer zonaId,
                                                         SolicitudRegistro s) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("reporte_id", id);
        p.put("radicado", radicado.valor());
        p.put("tipo", plan.tipo().name());
        p.put("principal_id", plan.esVinculado() ? plan.principal().id() : null);
        p.put("luminaria_id", luminaria == null ? null : luminaria.id());
        p.put("poste_codigo", luminaria == null ? null : luminaria.posteCodigo());
        p.put("poste_ubicacion", luminaria == null ? null : punto(luminaria.posteLat(), luminaria.posteLon()));
        p.put("ubicacion", punto(s.lat(), s.lon()));
        p.put("zona_id", zonaId);
        p.put("tipo_falla", s.tipoFalla().name());
        p.put("prioridad", plan.prioridad() == null ? null : plan.prioridad().name());
        p.put("vence_en", Fechas.iso(plan.venceEn()));
        p.put("canal", s.canal().name());
        p.put("reincidencia_de", plan.reincidenciaDe());
        return p;
    }

    private static Map<String, Object> punto(double lat, double lon) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("lat", lat);
        m.put("lon", lon);
        return m;
    }

    private static String vacioANulo(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private String huella(SolicitudRegistro solicitud) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(escribir(solicitud).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String escribir(Object valor) {
        try {
            return json.writeValueAsString(valor);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private ResultadoRegistro leer(String cuerpo) {
        try {
            return json.readValue(cuerpo, ResultadoRegistro.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
