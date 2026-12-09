package co.alumbrado.reportes.dominio;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Normaliza las referencias que dicta una persona por teléfono (Query 2): dirección, barrio o cruce de calles.
 * La búsqueda compara textos normalizados igual en Java y en SQL: minúsculas, sin tildes, sin signos (# . , - °) y
 * con un solo espacio. Las abreviaturas comunes se escriben completas (cl → calle, cra → carrera), así que el
 * catálogo debe guardar las direcciones con las palabras completas, por ejemplo "Calle 5 # 38-20".
 */
public final class ReferenciaDireccion {

    public static final int MINIMO_CARACTERES = 3;

    private static final Pattern MARCAS = Pattern.compile("\\p{M}+");
    private static final Pattern SIGNOS = Pattern.compile("[#.,°º-]+");
    private static final Pattern ESPACIOS = Pattern.compile("\\s+");
    private static final Pattern SEPARADOR_CRUCE = Pattern.compile("\\s+(con|y|x|&)\\s+");
    private static final Map<String, String> ABREVIATURAS = Map.ofEntries(
            Map.entry("cl", "calle"), Map.entry("cll", "calle"), Map.entry("clle", "calle"),
            Map.entry("cra", "carrera"), Map.entry("kra", "carrera"), Map.entry("kr", "carrera"),
            Map.entry("cr", "carrera"), Map.entry("carr", "carrera"),
            Map.entry("av", "avenida"), Map.entry("avda", "avenida"),
            Map.entry("dg", "diagonal"), Map.entry("diag", "diagonal"),
            Map.entry("tv", "transversal"), Map.entry("tr", "transversal"), Map.entry("trans", "transversal"),
            Map.entry("no", ""));

    private ReferenciaDireccion() {
    }

    /** "Cl. 5 # 38-20" → "calle 5 38 20". */
    public static String normalizar(String texto) {
        if (texto == null) {
            return "";
        }
        String s = Normalizer.normalize(texto, Normalizer.Form.NFD);
        s = MARCAS.matcher(s).replaceAll("").toLowerCase(Locale.ROOT);
        s = SIGNOS.matcher(s).replaceAll(" ");
        StringBuilder sb = new StringBuilder();
        for (String palabra : ESPACIOS.split(s.trim())) {
            String completa = ABREVIATURAS.getOrDefault(palabra, palabra);
            if (!completa.isEmpty()) {
                if (!sb.isEmpty()) {
                    sb.append(' ');
                }
                sb.append(completa);
            }
        }
        return sb.toString();
    }

    /** Escapa los comodines de LIKE (% y _) para buscar el texto tal cual. */
    public static String escaparLike(String texto) {
        return texto.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /**
     * Un cruce "Calle 5 con Carrera 38" se busca como las direcciones que empiezan por "calle 5 38 " (sobre la calle 5,
     * a la altura de la carrera 38) o por "carrera 38 5 " (sobre la carrera 38, a la altura de la calle 5).
     */
    public static Cruce cruce(String texto) {
        String[] vias = SEPARADOR_CRUCE.split(normalizarCruce(texto));
        if (vias.length != 2 || vias[0].isBlank() || vias[1].isBlank()
                || !vias[0].contains(" ") || !vias[1].contains(" ")) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "Indique el cruce con dos vías, por ejemplo \"Calle 5 con Carrera 38\".", "cruce");
        }
        String via1 = vias[0].trim();
        String via2 = vias[1].trim();
        return new Cruce(via1 + " " + numero(via2) + " ", via2 + " " + numero(via1) + " ");
    }

    /** "Calle 5&Carrera 38": el & se separa para que quede como una palabra. */
    private static String normalizarCruce(String texto) {
        return normalizar(texto == null ? "" : texto.replace("&", " & "));
    }

    private static String numero(String via) {
        return via.substring(via.lastIndexOf(' ') + 1);
    }

    /** Prefijos de dirección normalizada que corresponden al cruce. */
    public record Cruce(String prefijo1, String prefijo2) {
    }
}
