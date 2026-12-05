package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.ReporteRepositorio.EstadoPublico;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.Radicado;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Query 3: consultar un radicado (JS 1.2). Pública: solo estado, fecha del último cambio y novedad. */
@Service
public class ConsultarRadicado {

    private final ReporteRepositorio reportes;

    public ConsultarRadicado(ReporteRepositorio reportes) {
        this.reportes = reportes;
    }

    @Transactional(readOnly = true)
    public EstadoPublico ejecutar(String radicado) {
        // Un formato inválido responde igual que un radicado desconocido: no da pistas sobre cuáles existen.
        if (!Radicado.esValido(radicado)) {
            throw desconocido();
        }
        return reportes.estadoPublico(new Radicado(radicado)).orElseThrow(ConsultarRadicado::desconocido);
    }

    private static ErrorDeNegocio desconocido() {
        return ErrorDeNegocio.noEncontrado("RADICADO_DESCONOCIDO", "No encontramos un reporte con ese radicado.");
    }
}
