package co.alumbrado.reportes.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ReglasRegistroTest {

    private static final Instant AHORA = Instant.parse("2026-12-05T21:00:00Z");

    @Test
    void conPrincipalActivoQuedaVinculado() {
        PrincipalActivo principal = ReglasPrioridadTest.principal(Prioridad.NORMAL, 0);
        PlanRegistro plan = ReglasRegistro.planificar(Eleccion.LUMINARIA_CONFIRMADA, TipoFalla.APAGADA,
                Optional.of(principal), Optional.empty(), AHORA);
        assertTrue(plan.esVinculado());
        assertSame(principal, plan.principal());
        assertNull(plan.prioridad());
        assertNull(plan.venceEn());
        assertTrue(plan.cambioPrincipal().isEmpty());
    }

    @Test
    void laEleccionOtraTambienSeVinculaALaLuminariaElegida() {
        PlanRegistro plan = ReglasRegistro.planificar(Eleccion.OTRA, TipoFalla.APAGADA,
                Optional.of(ReglasPrioridadTest.principal(Prioridad.NORMAL, 0)), Optional.empty(), AHORA);
        assertTrue(plan.esVinculado());
    }

    @Test
    void sinPrincipalActivoQuedaPrincipalNormal() {
        PlanRegistro plan = ReglasRegistro.planificar(Eleccion.LUMINARIA_CONFIRMADA, TipoFalla.APAGADA,
                Optional.empty(), Optional.empty(), AHORA);
        assertEquals(TipoReporte.PRINCIPAL, plan.tipo());
        assertEquals(Prioridad.NORMAL, plan.prioridad());
        assertEquals(AHORA.plus(Duration.ofHours(72)), plan.venceEn());
        assertFalse(plan.esReincidencia());
    }

    @Test
    void cierreDeHace30DiasOMenosEsReincidenciaAlta() {
        CierreAnterior cierre = new CierreAnterior(41L, AHORA.minus(Duration.ofDays(30)));
        PlanRegistro plan = ReglasRegistro.planificar(Eleccion.LUMINARIA_CONFIRMADA, TipoFalla.INTERMITENTE,
                Optional.empty(), Optional.of(cierre), AHORA);
        assertEquals(Long.valueOf(41L), plan.reincidenciaDe());
        assertEquals(Prioridad.ALTA, plan.prioridad());
    }

    @Test
    void reincidenciaConRiesgoElectricoEsEmergencia() {
        CierreAnterior cierre = new CierreAnterior(41L, AHORA.minus(Duration.ofDays(2)));
        PlanRegistro plan = ReglasRegistro.planificar(Eleccion.LUMINARIA_CONFIRMADA, TipoFalla.CABLES_EXPUESTOS,
                Optional.empty(), Optional.of(cierre), AHORA);
        assertTrue(plan.esReincidencia());
        assertEquals(Prioridad.EMERGENCIA, plan.prioridad());
    }

    @Test
    void cierreDeHaceMasDe30DiasEsFallaNueva() {
        CierreAnterior cierre = new CierreAnterior(41L, AHORA.minus(Duration.ofDays(30)).minusSeconds(1));
        PlanRegistro plan = ReglasRegistro.planificar(Eleccion.LUMINARIA_CONFIRMADA, TipoFalla.APAGADA,
                Optional.empty(), Optional.of(cierre), AHORA);
        assertFalse(plan.esReincidencia());
        assertEquals(Prioridad.NORMAL, plan.prioridad());
    }

    @Test
    void noSeQuedaPrincipalPendienteDeIdentificar() {
        PlanRegistro plan = ReglasRegistro.planificar(Eleccion.NO_SE, TipoFalla.POSTE_CAIDO,
                Optional.empty(), Optional.empty(), AHORA);
        assertEquals(TipoReporte.PRINCIPAL, plan.tipo());
        assertEquals(Prioridad.EMERGENCIA, plan.prioridad());
        assertEquals(AHORA.plus(Duration.ofHours(4)), plan.venceEn());
    }

    @Test
    void laEleccionSeLeeDeLaApi() {
        assertEquals(Eleccion.NO_SE, Eleccion.desdeApi("no_se"));
        assertTrue(Eleccion.desdeApi("luminaria_confirmada").exigeLuminaria());
    }
}
