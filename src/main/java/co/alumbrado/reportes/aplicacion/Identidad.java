package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.Rol;
import java.util.Arrays;

/**
 * Quién hace el cambio.
 *
 * - Si viene de una petición, el BFF validó el token y envía la identidad en las cabeceras X-Usuario-Id,
 *   X-Usuario-Rol y X-Correlation-Id (ADR-0016). Sin cabeceras de usuario es el ciudadano, que no tiene cuenta.
 * - Si viene de un evento de ms-operaciones, el actor es quien hizo el cambio allá (el técnico, el auditor o el
 *   supervisor) o el sistema, y causationId es el event_id que lo causó (catálogo de eventos).
 */
public record Identidad(String usuarioId, Rol rol, String correlationId, String causationId) {

    public static final String ACTOR_CIUDADANO = "ciudadano";
    public static final String ACTOR_SISTEMA = "ms-reportes";
    public static final String ROL_SISTEMA = "SISTEMA";

    /** Identidad de una petición HTTP (sin evento que la cause). */
    public Identidad(String usuarioId, Rol rol, String correlationId) {
        this(usuarioId, rol, correlationId, null);
    }

    public static Identidad anonima(String correlationId) {
        return new Identidad(null, null, correlationId, null);
    }

    /** Cambios que hace el servicio al reaccionar a un evento de otro servicio. */
    public static Identidad sistema(String correlationId, String causationId) {
        return new Identidad(ACTOR_SISTEMA, null, correlationId, causationId);
    }

    /**
     * Actor de un evento de ms-operaciones. Si su rol es uno de los del realm (por ejemplo AUDITOR), el historial lo
     * muestra como actor (saga 3); si no (SISTEMA), el actor es este servicio.
     */
    public static Identidad desdeEvento(String actorId, String actorRol, String correlationId, String causationId) {
        if (actorId != null && actorRol != null) {
            for (Rol r : Rol.values()) {
                if (r.name().equals(actorRol)) {
                    return new Identidad(actorId, r, correlationId, causationId);
                }
            }
        }
        return sistema(correlationId, causationId);
    }

    public boolean tieneSesion() {
        return usuarioId != null && rol != null;
    }

    public boolean es(Rol otro) {
        return tieneSesion() && rol == otro;
    }

    public boolean esSistema() {
        return rol == null && ACTOR_SISTEMA.equals(usuarioId);
    }

    /** Para el historial y los eventos (RNF-07). */
    public String actorId() {
        if (tieneSesion() || esSistema()) {
            return usuarioId;
        }
        return ACTOR_CIUDADANO;
    }

    public String actorRol() {
        if (tieneSesion()) {
            return rol.name();
        }
        return esSistema() ? ROL_SISTEMA : Rol.CIUDADANO.name();
    }

    /** El BFF ya revisó el rol; el servicio lo vuelve a revisar porque es quien conoce el recurso (ADR-0014). */
    public void exigirRol(Rol... permitidos) {
        if (!tieneSesion()) {
            throw ErrorDeNegocio.noAutorizado("IDENTIDAD_AUSENTE", "Esta operación necesita un usuario con sesión.");
        }
        if (Arrays.stream(permitidos).noneMatch(r -> r == rol)) {
            throw ErrorDeNegocio.noAutorizado("ROL_NO_AUTORIZADO",
                    "El rol " + rol + " no puede hacer esta operación.");
        }
    }
}
