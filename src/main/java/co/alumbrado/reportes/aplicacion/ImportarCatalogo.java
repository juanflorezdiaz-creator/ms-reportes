package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio.PosteGuardado;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.LectorCsv;
import co.alumbrado.reportes.dominio.Rol;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Action 17: el administrador importa el catálogo (JS 6.1). Crea o actualiza por código, todo o nada: si una fila no
 * es válida no se guarda nada y la respuesta indica la fila y el motivo (campo detalle).
 *
 * - POSTES_LUMINARIAS_CSV: una fila por luminaria. Columnas obligatorias poste_codigo, lat, lon, zona_codigo,
 *   luminaria_codigo y tipo; opcionales direccion, barrio y activa (true por defecto). Un poste con varias luminarias
 *   se repite con los mismos datos. La zona debe existir: se importan primero las zonas.
 * - ZONAS_GEOJSON: FeatureCollection con properties.codigo, properties.nombre y una geometría Polygon o MultiPolygon.
 */
@Service
public class ImportarCatalogo {

    public static final String CSV = "POSTES_LUMINARIAS_CSV";
    public static final String GEOJSON = "ZONAS_GEOJSON";
    public static final int MAXIMO_FILAS = 50_000;
    static final List<String> OBLIGATORIAS = List.of("poste_codigo", "lat", "lon", "zona_codigo", "luminaria_codigo",
            "tipo");

    private final CatalogoRepositorio catalogo;
    private final ObjectMapper json;

    public ImportarCatalogo(CatalogoRepositorio catalogo, ObjectMapper json) {
        this.catalogo = catalogo;
        this.json = json;
    }

    public record Resultado(int creados, int actualizados) {
    }

    @Transactional
    public Resultado ejecutar(String tipo, byte[] archivo, Identidad identidad) {
        identidad.exigirRol(Rol.ADMINISTRADOR);
        if (archivo == null || archivo.length == 0) {
            throw invalido("El archivo está vacío.", "archivo");
        }
        String texto = new String(archivo, StandardCharsets.UTF_8);
        if (CSV.equals(tipo)) {
            return importarPostes(texto);
        }
        if (GEOJSON.equals(tipo)) {
            return importarZonas(texto);
        }
        throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                "El tipo debe ser " + CSV + " o " + GEOJSON + ".", "tipo");
    }

    // ---------- Postes y luminarias (CSV) ----------

    private record FilaPoste(int fila, String poste, double lat, double lon, String direccion, String barrio,
                             int zonaId, String luminaria, String tipo, boolean activa) {

        boolean mismoPosteQue(FilaPoste o) {
            return lat == o.lat && lon == o.lon && zonaId == o.zonaId && Objects.equals(direccion, o.direccion)
                    && Objects.equals(barrio, o.barrio);
        }
    }

    private Resultado importarPostes(String texto) {
        LectorCsv.Contenido csv = LectorCsv.leer(texto);
        Map<String, Integer> columnas = new HashMap<>();
        for (int i = 0; i < csv.encabezado().size(); i++) {
            columnas.put(csv.encabezado().get(i), i);
        }
        for (String obligatoria : OBLIGATORIAS) {
            if (!columnas.containsKey(obligatoria)) {
                throw invalido("Falta la columna " + obligatoria + " en el encabezado.", "fila 1");
            }
        }
        if (csv.filas().isEmpty()) {
            throw invalido("El archivo no tiene filas de datos.", "fila 2");
        }
        if (csv.filas().size() > MAXIMO_FILAS) {
            throw invalido("El archivo tiene más de " + MAXIMO_FILAS + " filas; divídalo.", "archivo");
        }

        Map<String, Integer> zonas = new HashMap<>();
        Map<String, FilaPoste> postes = new LinkedHashMap<>();
        Map<String, FilaPoste> luminarias = new LinkedHashMap<>();
        for (LectorCsv.Fila f : csv.filas()) {
            FilaPoste fila = leerFila(f, columnas, csv.separador(), zonas);
            FilaPoste anterior = postes.putIfAbsent(fila.poste(), fila);
            if (anterior != null && !anterior.mismoPosteQue(fila)) {
                throw invalido("El poste " + fila.poste() + " tiene datos distintos a los de la fila "
                        + anterior.fila() + ".", "fila " + f.numero());
            }
            FilaPoste repetida = luminarias.putIfAbsent(fila.luminaria(), fila);
            if (repetida != null) {
                throw invalido("La luminaria " + fila.luminaria() + " ya aparece en la fila " + repetida.fila() + ".",
                        "fila " + f.numero());
            }
        }

        int creados = 0;
        int actualizados = 0;
        Map<String, Long> idsPostes = new HashMap<>();
        for (FilaPoste p : postes.values()) {
            PosteGuardado g = catalogo.guardarPoste(p.poste(), p.lat(), p.lon(), p.direccion(), p.barrio(), p.zonaId());
            idsPostes.put(p.poste(), g.id());
            if (g.creado()) {
                creados++;
            } else {
                actualizados++;
            }
        }
        for (FilaPoste l : luminarias.values()) {
            if (catalogo.guardarLuminaria(l.luminaria(), idsPostes.get(l.poste()), l.tipo(), l.activa())) {
                creados++;
            } else {
                actualizados++;
            }
        }
        return new Resultado(creados, actualizados);
    }

    private FilaPoste leerFila(LectorCsv.Fila f, Map<String, Integer> columnas, char separador,
                               Map<String, Integer> zonas) {
        String donde = "fila " + f.numero();
        String poste = obligatorio(f, columnas, "poste_codigo", 30);
        String luminaria = obligatorio(f, columnas, "luminaria_codigo", 30);
        String tipo = obligatorio(f, columnas, "tipo", 30).toUpperCase(Locale.ROOT);
        String zona = obligatorio(f, columnas, "zona_codigo", 20);
        double lat = numero(f, columnas, "lat", separador, -90, 90);
        double lon = numero(f, columnas, "lon", separador, -180, 180);
        String direccion = opcional(f, columnas, "direccion", 150);
        String barrio = opcional(f, columnas, "barrio", 80);
        String activaTexto = opcional(f, columnas, "activa", 5);

        Integer zonaId = zonas.computeIfAbsent(zona, c -> catalogo.idDeZona(c).orElse(null));
        if (zonaId == null) {
            throw invalido("La zona " + zona + " no existe; importe primero las zonas.", donde);
        }
        return new FilaPoste(f.numero(), poste, lat, lon, direccion, barrio, zonaId, luminaria, tipo,
                activa(activaTexto, donde));
    }

    private static String valor(LectorCsv.Fila f, Map<String, Integer> columnas, String columna) {
        Integer i = columnas.get(columna);
        if (i == null || i >= f.campos().size()) {
            return null;
        }
        String v = f.campos().get(i).trim();
        return v.isEmpty() ? null : v;
    }

    private static String obligatorio(LectorCsv.Fila f, Map<String, Integer> columnas, String columna, int maximo) {
        String v = valor(f, columnas, columna);
        if (v == null) {
            throw invalido("Falta " + columna + ".", "fila " + f.numero());
        }
        return largo(v, columna, maximo, f);
    }

    private static String opcional(LectorCsv.Fila f, Map<String, Integer> columnas, String columna, int maximo) {
        String v = valor(f, columnas, columna);
        return v == null ? null : largo(v, columna, maximo, f);
    }

    private static String largo(String v, String columna, int maximo, LectorCsv.Fila f) {
        if (v.length() > maximo) {
            throw invalido(columna + " tiene más de " + maximo + " caracteres.", "fila " + f.numero());
        }
        return v;
    }

    /** Con separador punto y coma se acepta coma decimal (3,4372), como la exporta Excel en español. */
    private static double numero(LectorCsv.Fila f, Map<String, Integer> columnas, String columna, char separador,
                                 double minimo, double maximo) {
        String v = obligatorio(f, columnas, columna, 20);
        String normalizado = separador == ';' ? v.replace(',', '.') : v;
        double d;
        try {
            d = Double.parseDouble(normalizado);
        } catch (NumberFormatException e) {
            throw invalido(columna + " no es un número: " + v, "fila " + f.numero());
        }
        if (Double.isNaN(d) || d < minimo || d > maximo) {
            throw invalido(columna + " fuera de rango: " + v, "fila " + f.numero());
        }
        return d;
    }

    private static boolean activa(String v, String donde) {
        if (v == null) {
            return true;
        }
        return switch (v.toLowerCase(Locale.ROOT)) {
            case "true", "si", "sí", "1", "s" -> true;
            case "false", "no", "0", "n" -> false;
            default -> throw invalido("activa debe ser true o false: " + v, donde);
        };
    }

    // ---------- Zonas (GeoJSON) ----------

    private Resultado importarZonas(String texto) {
        JsonNode raiz;
        try {
            raiz = json.readTree(texto.startsWith("﻿") ? texto.substring(1) : texto);
        } catch (JsonProcessingException e) {
            throw invalido("El archivo no es un JSON válido.",
                    e.getLocation() == null ? "archivo" : "línea " + e.getLocation().getLineNr());
        }
        if (raiz == null || !"FeatureCollection".equals(raiz.path("type").asText())
                || !raiz.path("features").isArray()) {
            throw invalido("El GeoJSON debe ser una FeatureCollection con una lista features.", "type");
        }
        JsonNode features = raiz.get("features");
        if (features.isEmpty()) {
            throw invalido("La FeatureCollection no tiene zonas.", "features");
        }

        Map<String, Integer> codigos = new HashMap<>();
        Map<String, Integer> nombres = new HashMap<>();
        int creados = 0;
        int actualizados = 0;
        for (int i = 0; i < features.size(); i++) {
            JsonNode f = features.get(i);
            String donde = "feature " + (i + 1);
            String codigo = texto(f.path("properties").path("codigo"));
            String nombre = texto(f.path("properties").path("nombre"));
            JsonNode geometria = f.path("geometry");
            if (codigo == null || codigo.length() > 20) {
                throw invalido("properties.codigo es obligatorio (máximo 20 caracteres).", donde);
            }
            if (nombre == null || nombre.length() > 80) {
                throw invalido("properties.nombre es obligatorio (máximo 80 caracteres).", donde);
            }
            String tipoGeometria = geometria.path("type").asText();
            if (!"Polygon".equals(tipoGeometria) && !"MultiPolygon".equals(tipoGeometria)) {
                throw invalido("La geometría debe ser Polygon o MultiPolygon.", donde);
            }
            Integer otroCodigo = codigos.putIfAbsent(codigo, i + 1);
            if (otroCodigo != null) {
                throw invalido("La zona " + codigo + " ya aparece en la feature " + otroCodigo + ".", donde);
            }
            Integer otroNombre = nombres.putIfAbsent(nombre, i + 1);
            if (otroNombre != null) {
                throw invalido("El nombre " + nombre + " ya aparece en la feature " + otroNombre + ".", donde);
            }
            String geoJson = geometria.toString();
            if (!catalogo.geometriaValida(geoJson)) {
                throw invalido("La geometría no es válida (polígono abierto, que se cruza o mal formado).", donde);
            }
            Optional<String> conEseNombre = catalogo.zonaConNombre(nombre, codigo);
            if (conEseNombre.isPresent()) {
                throw invalido("La zona " + conEseNombre.get() + " ya usa el nombre " + nombre + ".", donde);
            }
            if (catalogo.guardarZona(codigo, nombre, geoJson)) {
                creados++;
            } else {
                actualizados++;
            }
        }
        return new Resultado(creados, actualizados);
    }

    private static String texto(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) {
            return null;
        }
        String s = n.asText().trim();
        return s.isEmpty() ? null : s;
    }

    private static ErrorDeNegocio invalido(String mensaje, String detalle) {
        return ErrorDeNegocio.datosInvalidos("IMPORTACION_INVALIDA", mensaje, detalle);
    }
}
