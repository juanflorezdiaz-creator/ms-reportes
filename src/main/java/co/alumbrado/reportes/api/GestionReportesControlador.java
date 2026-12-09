package co.alumbrado.reportes.api;

import co.alumbrado.reportes.aplicacion.AnularReporte;
import co.alumbrado.reportes.aplicacion.DesvincularReporte;
import co.alumbrado.reportes.aplicacion.Fechas;
import co.alumbrado.reportes.aplicacion.IdentificarLuminaria;
import co.alumbrado.reportes.aplicacion.Identidad;
import co.alumbrado.reportes.aplicacion.ReclasificarPrioridad;
import co.alumbrado.reportes.aplicacion.VincularReporte;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Consola del operador y del supervisor: Actions 2 a 6 (JS 2.2, JS 4.2). */
@RestController
public class GestionReportesControlador {

    private final VincularReporte vincular;
    private final DesvincularReporte desvincular;
    private final IdentificarLuminaria identificar;
    private final AnularReporte anular;
    private final ReclasificarPrioridad reclasificar;

    public GestionReportesControlador(VincularReporte vincular, DesvincularReporte desvincular,
                                      IdentificarLuminaria identificar, AnularReporte anular,
                                      ReclasificarPrioridad reclasificar) {
        this.vincular = vincular;
        this.desvincular = desvincular;
        this.identificar = identificar;
        this.anular = anular;
        this.reclasificar = reclasificar;
    }

    @PostMapping("/reportes/{radicado}/vincular")
    public Dtos.VinculoResultado vincular(@PathVariable String radicado, @Valid @RequestBody Dtos.Vinculacion cuerpo,
                                          Identidad identidad) {
        VincularReporte.Resultado r = vincular.ejecutar(radicado, cuerpo.radicadoPrincipal(), identidad);
        return new Dtos.VinculoResultado(r.radicado(), r.radicadoPrincipal());
    }

    @PostMapping("/reportes/{radicado}/desvincular")
    public Dtos.RadicadoEstado desvincular(@PathVariable String radicado,
                                           @Valid @RequestBody(required = false) Dtos.Desvinculacion cuerpo,
                                           Identidad identidad) {
        DesvincularReporte.Resultado r = desvincular.ejecutar(radicado,
                cuerpo == null ? null : cuerpo.luminariaCodigo(), identidad);
        return new Dtos.RadicadoEstado(r.radicado(), r.estado());
    }

    @PutMapping("/reportes/{radicado}/luminaria")
    public Dtos.LuminariaIdentificada identificar(@PathVariable String radicado,
                                                  @Valid @RequestBody Dtos.IdentificacionLuminaria cuerpo,
                                                  Identidad identidad) {
        IdentificarLuminaria.Resultado r = identificar.ejecutar(radicado, cuerpo.luminariaCodigo(), identidad);
        return new Dtos.LuminariaIdentificada(r.radicado(), r.luminariaCodigo());
    }

    @PostMapping("/reportes/{radicado}/anular")
    public Dtos.AnulacionResultado anular(@PathVariable String radicado, @Valid @RequestBody Dtos.Anulacion cuerpo,
                                          Identidad identidad) {
        AnularReporte.Resultado r = anular.ejecutar(radicado, cuerpo.motivo(), cuerpo.radicadoAPromover(), identidad);
        return new Dtos.AnulacionResultado(r.radicado(), r.estado(), r.motivo(), r.vinculadosAnulados(),
                r.radicadoPromovido());
    }

    @PutMapping("/reportes/{radicado}/prioridad")
    public Dtos.PrioridadResultado reclasificar(@PathVariable String radicado,
                                                @Valid @RequestBody Dtos.Reclasificacion cuerpo, Identidad identidad) {
        ReclasificarPrioridad.Resultado r = reclasificar.ejecutar(radicado, cuerpo.prioridad(), cuerpo.motivo(),
                identidad);
        return new Dtos.PrioridadResultado(r.prioridad(), Fechas.local(r.venceEn()));
    }
}
