package co.alumbrado.reportes.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Transiciones del estado público y regla de la saga 1 (T2) para programar un reporte. */
class TransicionesTest {

    @Test
    void lasTransicionesSonLasDelModeloDeDominio() {
        assertThat(EstadoReporte.RECIBIDO.puedePasarA(EstadoReporte.PROGRAMADO)).isTrue();
        assertThat(EstadoReporte.RECIBIDO.puedePasarA(EstadoReporte.REPARADO)).isFalse();
        assertThat(EstadoReporte.PROGRAMADO.puedePasarA(EstadoReporte.RECIBIDO)).isTrue();
        assertThat(EstadoReporte.PROGRAMADO.puedePasarA(EstadoReporte.REPARADO)).isTrue();
        assertThat(EstadoReporte.REPARADO.puedePasarA(EstadoReporte.PROGRAMADO)).isTrue();
        assertThat(EstadoReporte.REPARADO.puedePasarA(EstadoReporte.CERRADO)).isTrue();
        assertThat(EstadoReporte.REPARADO.puedePasarA(EstadoReporte.ANULADO)).isFalse();
        for (EstadoReporte destino : EstadoReporte.values()) {
            assertThat(EstadoReporte.CERRADO.puedePasarA(destino)).isFalse();
            assertThat(EstadoReporte.ANULADO.puedePasarA(destino)).isFalse();
        }
    }

    @Test
    void soloSeProgramaUnPrincipalRecibidoConLuminaria() {
        assertThat(MotivoRechazoProgramacion.evaluar(TipoReporte.PRINCIPAL, EstadoReporte.RECIBIDO, true)).isEmpty();
        assertThat(MotivoRechazoProgramacion.evaluar(TipoReporte.PRINCIPAL, EstadoReporte.RECIBIDO, false))
                .isEqualTo(Optional.of(MotivoRechazoProgramacion.SIN_LUMINARIA));
        assertThat(MotivoRechazoProgramacion.evaluar(TipoReporte.PRINCIPAL, EstadoReporte.PROGRAMADO, true))
                .isEqualTo(Optional.of(MotivoRechazoProgramacion.YA_PROGRAMADO));
        assertThat(MotivoRechazoProgramacion.evaluar(TipoReporte.PRINCIPAL, EstadoReporte.ANULADO, true))
                .isEqualTo(Optional.of(MotivoRechazoProgramacion.ANULADO));
        assertThat(MotivoRechazoProgramacion.evaluar(TipoReporte.PRINCIPAL, EstadoReporte.CERRADO, true))
                .isEqualTo(Optional.of(MotivoRechazoProgramacion.CERRADO));
        assertThat(MotivoRechazoProgramacion.evaluar(TipoReporte.VINCULADO, null, true))
                .isEqualTo(Optional.of(MotivoRechazoProgramacion.VINCULADO));
    }

    @Test
    void laNovedadNoMuestraDatosInternos() {
        assertThat(Novedad.deVisitaSinReparacion("FALTA_MATERIAL")).isEqualTo("En espera de material.");
        assertThat(Novedad.deVisitaSinReparacion("ALGO_NUEVO")).isEqualTo("La cuadrilla visitó el punto y debe volver.");
        assertThat(Novedad.deVisitaSinReparacion(null)).isNotBlank();
    }
}
