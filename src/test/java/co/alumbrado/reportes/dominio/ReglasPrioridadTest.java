package co.alumbrado.reportes.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ReglasPrioridadTest {

    private static final Instant CREADO = Instant.parse("2026-11-19T12:40:00Z");

    @Test
    void elRiesgoElectricoSeEvaluaPrimero() {
        assertEquals(Prioridad.EMERGENCIA, ReglasPrioridad.calcular(TipoFalla.CHISPAS, true, 10));
        assertEquals(Prioridad.EMERGENCIA, ReglasPrioridad.calcular(TipoFalla.POSTE_CAIDO, false, 0));
        assertEquals(Prioridad.EMERGENCIA, ReglasPrioridad.calcular(TipoFalla.CABLES_EXPUESTOS, false, 0));
    }

    @Test
    void reincidenciaOCincoVinculadosEsAlta() {
        assertEquals(Prioridad.ALTA, ReglasPrioridad.calcular(TipoFalla.APAGADA, true, 0));
        assertEquals(Prioridad.ALTA, ReglasPrioridad.calcular(TipoFalla.APAGADA, false, 5));
        assertEquals(Prioridad.NORMAL, ReglasPrioridad.calcular(TipoFalla.APAGADA, false, 4));
    }

    @Test
    void losTiemposObjetivoSon4_24_y72Horas() {
        assertEquals(Instant.parse("2026-11-19T16:40:00Z"), Prioridad.EMERGENCIA.venceEn(CREADO));
        assertEquals(Instant.parse("2026-11-20T12:40:00Z"), Prioridad.ALTA.venceEn(CREADO));
        assertEquals(Instant.parse("2026-11-22T12:40:00Z"), Prioridad.NORMAL.venceEn(CREADO));
    }

    @Test
    void elQuintoVinculadoSubeElPrincipalAAltaDesdeSuCreacion() {
        Optional<CambioPrioridad> cambio = ReglasPrioridad.alVincular(principal(Prioridad.NORMAL, 4), TipoFalla.APAGADA);
        assertTrue(cambio.isPresent());
        assertEquals(Prioridad.ALTA, cambio.get().nueva());
        assertEquals(Prioridad.ALTA.venceEn(CREADO), cambio.get().venceEn());
        assertEquals(CambioPrioridad.MOTIVO_VINCULADOS, cambio.get().motivo());
    }

    @Test
    void unVinculadoConRiesgoElectricoSubeElPrincipalAEmergencia() {
        Optional<CambioPrioridad> cambio = ReglasPrioridad.alVincular(principal(Prioridad.NORMAL, 0), TipoFalla.CHISPAS);
        assertEquals(Prioridad.EMERGENCIA, cambio.orElseThrow().nueva());
        assertEquals(CambioPrioridad.MOTIVO_RIESGO_ELECTRICO, cambio.get().motivo());
    }

    @Test
    void unVinculadoNuncaBajaLaPrioridad() {
        assertTrue(ReglasPrioridad.alVincular(principal(Prioridad.EMERGENCIA, 7), TipoFalla.APAGADA).isEmpty());
        assertTrue(ReglasPrioridad.alVincular(principal(Prioridad.ALTA, 0), TipoFalla.APAGADA).isEmpty());
        assertTrue(ReglasPrioridad.alVincular(principal(Prioridad.NORMAL, 1), TipoFalla.INTERMITENTE).isEmpty());
    }

    static PrincipalActivo principal(Prioridad prioridad, int vinculados) {
        return new PrincipalActivo(1L, new Radicado("AP-2026-K2M8QD"), EstadoReporte.RECIBIDO, prioridad,
                TipoFalla.APAGADA, false, vinculados, CREADO, 0);
    }
}
