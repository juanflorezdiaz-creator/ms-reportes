package co.alumbrado.reportes.api;

import co.alumbrado.reportes.aplicacion.BuscarLuminariasCercanas;
import co.alumbrado.reportes.aplicacion.Identidad;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Query 1: luminarias cercanas (JS 1.1, JS 2.1). */
@RestController
public class LuminariasControlador {

    private final BuscarLuminariasCercanas buscarCercanas;

    public LuminariasControlador(BuscarLuminariasCercanas buscarCercanas) {
        this.buscarCercanas = buscarCercanas;
    }

    @GetMapping("/luminarias/cercanas")
    public List<Dtos.LuminariaCandidata> cercanas(@RequestParam double lat, @RequestParam double lon,
                                                  Identidad identidad) {
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "Coordenadas fuera de rango.", "lat, lon");
        }
        return buscarCercanas.ejecutar(lat, lon, identidad).stream()
                .map(l -> new Dtos.LuminariaCandidata(l.luminariaCodigo(), l.posteCodigo(),
                        new Dtos.Ubicacion(l.lat(), l.lon()), l.distanciaM(), l.tienePrincipalActivo(),
                        l.radicadoPrincipal()))
                .toList();
    }
}
