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

    record LuminariaBloqueada(long id, String codigo, String posteCodigo, double posteLat, double posteLon,
                              int zonaId) {
    }

    record LuminariaCercana(String luminariaCodigo, String posteCodigo, double lat, double lon, double distanciaM,
                            boolean tienePrincipalActivo, String radicadoPrincipal) {

        public LuminariaCercana sinRadicado() {
            return new LuminariaCercana(luminariaCodigo, posteCodigo, lat, lon, distanciaM, tienePrincipalActivo, null);
        }
    }
}
