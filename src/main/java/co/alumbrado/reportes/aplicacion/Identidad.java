package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.dominio.Rol;

/**
 * Quién hace la petición. El BFF validó el token y la envía en las cabeceras X-Usuario-Id, X-Usuario-Rol y
 * X-Correlation-Id (ADR-0016). Sin cabeceras de usuario es el ciudadano, que no tiene cuenta.
 */
public record Identidad(String usuarioId, Rol rol, String correlationId) {

    public static final String ACTOR_CIUDADANO = "ciudadano";

    public static Identidad anonima(String correlationId) {
        return new Identidad(null, null, correlationId);
    }

    public boolean tieneSesion() {
        return usuarioId != null && rol != null;
    }

    public boolean es(Rol otro) {
        return tieneSesion() && rol == otro;
    }

    /** Para el historial y los eventos (RNF-07). */
    public String actorId() {
        return tieneSesion() ? usuarioId : ACTOR_CIUDADANO;
    }

    public String actorRol() {
        return tieneSesion() ? rol.name() : Rol.CIUDADANO.name();
    }
}
