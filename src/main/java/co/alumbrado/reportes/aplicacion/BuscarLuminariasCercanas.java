package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio.LuminariaCercana;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Query 1: luminarias a 30 m o menos del punto, marcando las que tienen un principal activo (RF-20). */
@Service
public class BuscarLuminariasCercanas {

    public static final int RADIO_METROS = 30;

    private final CatalogoRepositorio catalogo;

    public BuscarLuminariasCercanas(CatalogoRepositorio catalogo) {
        this.catalogo = catalogo;
    }

    /**
     * El ciudadano sin sesión ve si la luminaria ya tiene un reporte activo, pero no su radicado: el radicado es
     * la llave para consultar un reporte y no debe quedar a la vista de cualquiera.
     */
    @Transactional(readOnly = true)
    public List<LuminariaCercana> ejecutar(double lat, double lon, Identidad identidad) {
        List<LuminariaCercana> cercanas = catalogo.luminariasCercanas(lat, lon, RADIO_METROS);
        if (identidad.tieneSesion()) {
            return cercanas;
        }
        return cercanas.stream().map(LuminariaCercana::sinRadicado).toList();
    }
}
