package co.alumbrado.reportes.api;

import co.alumbrado.reportes.aplicacion.ConsultarRadicado;
import co.alumbrado.reportes.aplicacion.Fechas;
import co.alumbrado.reportes.aplicacion.Identidad;
import co.alumbrado.reportes.aplicacion.RegistrarFalla;
import co.alumbrado.reportes.aplicacion.ReporteRepositorio;
import co.alumbrado.reportes.aplicacion.ResultadoRegistro;
import co.alumbrado.reportes.aplicacion.SolicitudRegistro;
import co.alumbrado.reportes.dominio.Eleccion;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Reportes: registrar una falla (Action 1) y consultar un radicado (Query 3). */
@RestController
public class ReportesControlador {

    private final RegistrarFalla registrarFalla;
    private final ConsultarRadicado consultarRadicado;

    public ReportesControlador(RegistrarFalla registrarFalla, ConsultarRadicado consultarRadicado) {
        this.registrarFalla = registrarFalla;
        this.consultarRadicado = consultarRadicado;
    }

    @PostMapping("/reportes")
    @ResponseStatus(HttpStatus.CREATED)
    public Dtos.ReporteRegistrado registrar(
            @Valid @RequestBody Dtos.RegistroReporte cuerpo,
            @RequestHeader(value = "Idempotency-Key", required = false) UUID claveIdempotencia,
            Identidad identidad) {
        ResultadoRegistro r = registrarFalla.ejecutar(aSolicitud(cuerpo), identidad, claveIdempotencia);
        return new Dtos.ReporteRegistrado(r.radicado(), r.tipo());
    }

    @GetMapping("/reportes/{radicado}")
    public Dtos.EstadoPublico consultar(@PathVariable String radicado) {
        ReporteRepositorio.EstadoPublico e = consultarRadicado.ejecutar(radicado);
        return new Dtos.EstadoPublico(e.radicado(), e.estado(), Fechas.local(e.ultimoCambio()), e.novedad());
    }

    private static SolicitudRegistro aSolicitud(Dtos.RegistroReporte c) {
        SolicitudRegistro.Contacto contacto = c.contacto() == null ? null : new SolicitudRegistro.Contacto(
                c.contacto().telefono(),
                c.contacto().correo(),
                Boolean.TRUE.equals(c.contacto().aceptaAvisoPrivacidad()),
                Boolean.TRUE.equals(c.contacto().aceptaAvisos()));
        return new SolicitudRegistro(
                c.ubicacion().lat(),
                c.ubicacion().lon(),
                c.tipoFalla(),
                c.canal(),
                Eleccion.desdeApi(c.eleccion()),
                c.luminariaCodigo(),
                c.descripcion(),
                c.fotoReferenciaClave(),
                contacto);
    }
}
