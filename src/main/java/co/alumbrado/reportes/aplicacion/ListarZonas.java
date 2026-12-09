package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.CatalogoRepositorio.Zona;
import co.alumbrado.reportes.dominio.Rol;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Zonas (comunas) para los filtros de la consola, del tablero y de las rutas. Incluye el id, porque ms-operaciones
 * identifica las zonas de sus cuadrillas y de la sugerencia de rutas con zona_id (el mismo de los eventos).
 */
@Service
public class ListarZonas {

    private final CatalogoRepositorio catalogo;

    public ListarZonas(CatalogoRepositorio catalogo) {
        this.catalogo = catalogo;
    }

    @Transactional(readOnly = true)
    public List<Zona> ejecutar(Identidad identidad) {
        identidad.exigirRol(Rol.OPERADOR, Rol.SUPERVISOR, Rol.AUDITOR, Rol.ADMINISTRADOR);
        return catalogo.zonas();
    }
}
