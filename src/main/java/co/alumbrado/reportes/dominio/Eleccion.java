package co.alumbrado.reportes.dominio;

import java.util.Arrays;

/**
 * Lo que confirma quien reporta frente a las luminarias cercanas (modelo de dominio, regla 1).
 * En la API viaja en minúsculas: luminaria_confirmada, otra, no_se.
 */
public enum Eleccion {
    LUMINARIA_CONFIRMADA("luminaria_confirmada"),
    OTRA("otra"),
    NO_SE("no_se");

    private final String valorApi;

    Eleccion(String valorApi) {
        this.valorApi = valorApi;
    }

    public String valorApi() {
        return valorApi;
    }

    /** luminaria_confirmada y otra traen el código de una luminaria del catálogo; no_se no. */
    public boolean exigeLuminaria() {
        return this != NO_SE;
    }

    public static Eleccion desdeApi(String valor) {
        return Arrays.stream(values())
                .filter(e -> e.valorApi.equals(valor))
                .findFirst()
                .orElseThrow(() -> ErrorDeNegocio.datosInvalidos(
                        "DATOS_INVALIDOS", "La elección debe ser luminaria_confirmada, otra o no_se.", "eleccion"));
    }
}
