package co.alumbrado.reportes.aplicacion;

import java.util.List;
import java.util.Optional;

/** Catálogo de zonas, postes y luminarias (lo mantiene el administrador). */
public interface CatalogoRepositorio {

    /**
     * Busca una luminaria activa y la bloquea hasta el final de la transacción. Así dos personas que reportan la
     * misma luminaria al mismo tiempo no crean dos principales: la segunda espera y queda vinculada.
     */
    Optional<LuminariaBloqueada> bloquearLuminaria(String codigo);

    Optional<Integer> zonaDelPunto(double lat, double lon);

    List<LuminariaCercana> luminariasCercanas(double lat, double lon, int radioMetros);

    // ---------- Query 2: buscar por referencia (textos ya normalizados con ReferenciaDireccion) ----------

    List<LuminariaPorReferencia> buscarPorDireccion(String direccionNormalizada, int limite);

    List<LuminariaPorReferencia> buscarPorBarrio(String barrioNormalizado, int limite);

    List<LuminariaPorReferencia> buscarPorCruce(String prefijo1, String prefijo2, int limite);

    // ---------- Zonas ----------

    List<Zona> zonas();

    Optional<Integer> idDeZona(String codigo);

    // ---------- Action 17: importar el catálogo ----------

    /** @return true si la zona se creó, false si se actualizó */
    boolean guardarZona(String codigo, String nombre, String geometriaGeoJson);

    /** La geometría es un Polygon o MultiPolygon válido para PostGIS. */
    boolean geometriaValida(String geometriaGeoJson);

    /** Código de otra zona que ya usa ese nombre (el nombre es único). */
    Optional<String> zonaConNombre(String nombre, String salvoCodigo);

    /** @return id del poste y si se creó */
    PosteGuardado guardarPoste(String codigo, double lat, double lon, String direccion, String barrio, int zonaId);

    /** @return true si la luminaria se creó, false si se actualizó */
    boolean guardarLuminaria(String codigo, long posteId, String tipo, boolean activa);

    record LuminariaBloqueada(long id, String codigo, String posteCodigo, double posteLat, double posteLon,
                              int zonaId) {
    }

    record LuminariaCercana(String luminariaCodigo, String posteCodigo, double lat, double lon, double distanciaM,
                            boolean tienePrincipalActivo, String radicadoPrincipal) {

        public LuminariaCercana sinRadicado() {
            return new LuminariaCercana(luminariaCodigo, posteCodigo, lat, lon, distanciaM, tienePrincipalActivo, null);
        }
    }

    record LuminariaPorReferencia(String luminariaCodigo, String posteCodigo, double lat, double lon,
                                  String direccion, String barrio, String radicadoPrincipal) {

        public boolean tienePrincipalActivo() {
            return radicadoPrincipal != null;
        }
    }

    record Zona(int id, String codigo, String nombre) {
    }

    record PosteGuardado(long id, boolean creado) {
    }
}
