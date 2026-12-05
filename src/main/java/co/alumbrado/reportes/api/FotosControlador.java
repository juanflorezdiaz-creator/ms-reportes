package co.alumbrado.reportes.api;

import co.alumbrado.reportes.aplicacion.AlmacenFotos.UrlSubida;
import co.alumbrado.reportes.aplicacion.Fechas;
import co.alumbrado.reportes.aplicacion.PedirUrlFotoReferencia;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Action 18: URL firmada para la foto de referencia del ciudadano. */
@RestController
public class FotosControlador {

    private final PedirUrlFotoReferencia pedirUrl;

    public FotosControlador(PedirUrlFotoReferencia pedirUrl) {
        this.pedirUrl = pedirUrl;
    }

    @PostMapping("/reportes/fotos/url")
    public Dtos.UrlFirmada pedirUrl(@Valid @RequestBody Dtos.SolicitudUrlFotoReferencia cuerpo) {
        UrlSubida u = pedirUrl.ejecutar(cuerpo.tipoContenido(), cuerpo.sha256());
        return new Dtos.UrlFirmada(u.clave(), u.url(), Fechas.local(u.expiraEn()));
    }
}
