package co.alumbrado.reportes.api;

import co.alumbrado.reportes.aplicacion.ConsultaReportes;
import co.alumbrado.reportes.aplicacion.ConsultarReportesInternos;
import co.alumbrado.reportes.aplicacion.ConsultarReportesInternos.Pagina;
import co.alumbrado.reportes.aplicacion.Fechas;
import co.alumbrado.reportes.aplicacion.Identidad;
import co.alumbrado.reportes.aplicacion.ListarZonas;
import co.alumbrado.reportes.dominio.EstadoReporte;
import co.alumbrado.reportes.dominio.Prioridad;
import co.alumbrado.reportes.dominio.TipoReporte;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Consultas internas de la consola y del BFF: Queries 4 y 5, detalle en lote y zonas. */
@RestController
public class ConsultasControlador {

    private final ConsultarReportesInternos consultar;
    private final ListarZonas listarZonas;

    public ConsultasControlador(ConsultarReportesInternos consultar, ListarZonas listarZonas) {
        this.consultar = consultar;
        this.listarZonas = listarZonas;
    }

    @GetMapping("/reportes")
    public Dtos.PaginaReportes filtrar(@RequestParam(required = false) String zona,
                                       @RequestParam(required = false) EstadoReporte estado,
                                       @RequestParam(required = false) Prioridad prioridad,
                                       @RequestParam(required = false) TipoReporte tipo,
                                       @RequestParam(defaultValue = "1") int pagina,
                                       @RequestParam(defaultValue = "50") int tamano,
                                       Identidad identidad) {
        String codigoZona = zona == null || zona.isBlank() ? null : zona.trim();
        Pagina<ConsultaReportes.ReporteResumen> p = consultar.filtrar(
                new ConsultaReportes.Filtro(codigoZona, estado, prioridad, tipo), pagina, tamano, identidad);
        List<Dtos.ReporteResumen> elementos = p.elementos().stream()
                .map(r -> new Dtos.ReporteResumen(r.radicado(), r.luminariaCodigo(), r.tipo(), r.zona(), r.estado(),
                        r.prioridad(), Fechas.local(r.venceEn())))
                .toList();
        return new Dtos.PaginaReportes(elementos, p.pagina(), p.tamano(), p.total());
    }

    @GetMapping("/reportes/sin-luminaria")
    public List<Dtos.ReporteSinLuminaria> sinLuminaria(Identidad identidad) {
        return consultar.sinLuminaria(identidad).stream()
                .map(r -> new Dtos.ReporteSinLuminaria(r.radicado(), new Dtos.Ubicacion(r.lat(), r.lon()),
                        r.referencias(), r.tipoFalla(), r.prioridad(), r.zona(), Fechas.local(r.creadoEn())))
                .toList();
    }

    @GetMapping("/reportes/lote")
    public List<Dtos.ReporteDetalle> lote(@RequestParam List<String> radicados, Identidad identidad) {
        return consultar.lote(radicados, identidad).stream()
                .map(d -> new Dtos.ReporteDetalle(d.radicado(), d.tipo(), d.radicadoPrincipal(), d.estado(),
                        d.prioridad(), Fechas.local(d.venceEn()), d.tipoFalla(), d.descripcion(), d.canal(),
                        d.luminariaCodigo(), d.posteCodigo(), d.direccion(), d.barrio(), d.zona(),
                        new Dtos.Ubicacion(d.lat(), d.lon()), d.novedad(), d.cantidadVinculados(), d.reincidenciaDe(),
                        d.tieneFotoReferencia(), Fechas.local(d.creadoEn())))
                .toList();
    }

    @GetMapping("/zonas")
    public List<Dtos.Zona> zonas(Identidad identidad) {
        return listarZonas.ejecutar(identidad).stream()
                .map(z -> new Dtos.Zona(z.id(), z.codigo(), z.nombre()))
                .toList();
    }
}
