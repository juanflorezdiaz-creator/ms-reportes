package co.alumbrado.reportes.dominio;

/**
 * La luminaria ya tiene un reporte principal activo (Action 4 y Action 3). La respuesta 409 incluye su radicado para
 * que el operador confirme si es la misma falla y lo vincule (esquema ConflictoPrincipal de docs/api.yml).
 */
public class LuminariaConPrincipalActivo extends ErrorDeNegocio {

    private static final long serialVersionUID = 1L;

    private final String radicadoPrincipal;

    public LuminariaConPrincipalActivo(String luminariaCodigo, String radicadoPrincipal) {
        super(Tipo.CONFLICTO, "LUMINARIA_CON_PRINCIPAL_ACTIVO",
                "Esa luminaria ya tiene un reporte activo. Confirme si es la misma falla para vincularlo.",
                luminariaCodigo);
        this.radicadoPrincipal = radicadoPrincipal;
    }

    public String radicadoPrincipal() {
        return radicadoPrincipal;
    }
}
