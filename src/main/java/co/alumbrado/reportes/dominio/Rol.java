package co.alumbrado.reportes.dominio;

/** Roles del realm de Keycloak (ADR-0014). Llegan en la cabecera X-Usuario-Rol (ADR-0016). */
public enum Rol {
    CIUDADANO,
    OPERADOR,
    TECNICO,
    SUPERVISOR,
    AUDITOR,
    ADMINISTRADOR
}
