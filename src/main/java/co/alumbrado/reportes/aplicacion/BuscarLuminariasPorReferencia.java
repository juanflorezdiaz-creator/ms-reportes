package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio.LuminariaPorReferencia;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.ReferenciaDireccion;
import co.alumbrado.reportes.dominio.Rol;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Query 2: el operador busca luminarias por la referencia que dicta la persona por teléfono (JS 2.1, JS 2.2): una
 * dirección, un barrio o un cruce de calles.
 *
 * Busca en las referencias del catálogo (dirección y barrio de cada poste). El documento de queries prevé además un
 * servicio de geocodificación con esta búsqueda como respaldo; el proyecto todavía no tiene ese servicio.
 */
@Service
public class BuscarLuminariasPorReferencia {

    public static final int LIMITE = 50;

    private final CatalogoRepositorio catalogo;

    public BuscarLuminariasPorReferencia(CatalogoRepositorio catalogo) {
        this.catalogo = catalogo;
    }

    @Transactional(readOnly = true)
    public List<LuminariaPorReferencia> ejecutar(String direccion, String barrio, String cruce, Identidad identidad) {
        identidad.exigirRol(Rol.OPERADOR, Rol.SUPERVISOR);
        long indicadas = Stream.of(direccion, barrio, cruce).filter(s -> s != null && !s.isBlank()).count();
        if (indicadas != 1) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "Indique una sola referencia: direccion, barrio o cruce.", "direccion, barrio, cruce");
        }
        if (cruce != null && !cruce.isBlank()) {
            ReferenciaDireccion.Cruce c = ReferenciaDireccion.cruce(cruce);
            return catalogo.buscarPorCruce(ReferenciaDireccion.escaparLike(c.prefijo1()),
                    ReferenciaDireccion.escaparLike(c.prefijo2()), LIMITE);
        }
        boolean porDireccion = direccion != null && !direccion.isBlank();
        String texto = ReferenciaDireccion.normalizar(porDireccion ? direccion : barrio);
        if (texto.length() < ReferenciaDireccion.MINIMO_CARACTERES) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "La referencia debe tener al menos " + ReferenciaDireccion.MINIMO_CARACTERES + " caracteres.",
                    porDireccion ? "direccion" : "barrio");
        }
        String patron = ReferenciaDireccion.escaparLike(texto);
        return porDireccion ? catalogo.buscarPorDireccion(patron, LIMITE) : catalogo.buscarPorBarrio(patron, LIMITE);
    }
}
