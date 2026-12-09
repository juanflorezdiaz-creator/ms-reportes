package co.alumbrado.reportes.aplicacion;

import co.alumbrado.reportes.aplicacion.ConsultaReportes.Filtro;
import co.alumbrado.reportes.aplicacion.ConsultaReportes.ReporteDetalle;
import co.alumbrado.reportes.aplicacion.ConsultaReportes.ReporteResumen;
import co.alumbrado.reportes.aplicacion.ConsultaReportes.ReporteSinLuminaria;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import co.alumbrado.reportes.dominio.Radicado;
import co.alumbrado.reportes.dominio.Rol;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consultas internas: filtrar reportes (Query 4), bandeja sin luminaria (Query 5) y detalle en lote para que el BFF
 * componga la jornada del técnico y la cola del auditor (ADR-0004).
 */
@Service
public class ConsultarReportesInternos {

    public static final int TAMANO_MAXIMO = 100;
    public static final int MAXIMO_LOTE = 100;
    public static final int MAXIMO_BANDEJA = 200;

    private final ConsultaReportes consulta;
    private final CatalogoRepositorio catalogo;

    public ConsultarReportesInternos(ConsultaReportes consulta, CatalogoRepositorio catalogo) {
        this.consulta = consulta;
        this.catalogo = catalogo;
    }

    public record Pagina<T>(List<T> elementos, int pagina, int tamano, long total) {
    }

    @Transactional(readOnly = true)
    public Pagina<ReporteResumen> filtrar(Filtro filtro, int pagina, int tamano, Identidad identidad) {
        identidad.exigirRol(Rol.OPERADOR, Rol.SUPERVISOR);
        if (pagina < 1 || tamano < 1 || tamano > TAMANO_MAXIMO) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "La página empieza en 1 y el tamaño va de 1 a " + TAMANO_MAXIMO + ".", "pagina, tamano");
        }
        if (filtro.zona() != null && catalogo.idDeZona(filtro.zona()).isEmpty()) {
            throw ErrorDeNegocio.datosInvalidos("ZONA_DESCONOCIDA", "La zona no existe.", filtro.zona());
        }
        List<ReporteResumen> elementos = consulta.filtrar(filtro, tamano, (pagina - 1) * tamano);
        return new Pagina<>(elementos, pagina, tamano, consulta.contar(filtro));
    }

    @Transactional(readOnly = true)
    public List<ReporteSinLuminaria> sinLuminaria(Identidad identidad) {
        identidad.exigirRol(Rol.OPERADOR, Rol.SUPERVISOR);
        return consulta.sinLuminaria(MAXIMO_BANDEJA);
    }

    /** Los radicados desconocidos se omiten; la respuesta conserva el orden pedido, sin repetidos. */
    @Transactional(readOnly = true)
    public List<ReporteDetalle> lote(List<String> radicados, Identidad identidad) {
        identidad.exigirRol(Rol.OPERADOR, Rol.TECNICO, Rol.SUPERVISOR, Rol.AUDITOR);
        Set<String> pedidos = new LinkedHashSet<>();
        for (String r : radicados) {
            String limpio = r == null ? "" : r.trim();
            if (!limpio.isEmpty()) {
                pedidos.add(limpio);
            }
        }
        if (pedidos.isEmpty() || pedidos.size() > MAXIMO_LOTE) {
            throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS",
                    "Indique entre 1 y " + MAXIMO_LOTE + " radicados separados por coma.", "radicados");
        }
        for (String r : pedidos) {
            if (!Radicado.esValido(r)) {
                throw ErrorDeNegocio.datosInvalidos("DATOS_INVALIDOS", "Radicado con formato inválido.", r);
            }
        }
        Map<String, ReporteDetalle> porRadicado = consulta.detalle(pedidos).stream()
                .collect(Collectors.toMap(ReporteDetalle::radicado, Function.identity()));
        return pedidos.stream().map(porRadicado::get).filter(d -> d != null).toList();
    }
}
