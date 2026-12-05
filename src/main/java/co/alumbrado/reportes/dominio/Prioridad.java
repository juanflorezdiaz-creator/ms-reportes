package co.alumbrado.reportes.dominio;

import java.time.Duration;
import java.time.Instant;

/** Prioridad y tiempo objetivo de reparación (modelo de dominio, regla 2). */
public enum Prioridad {
    EMERGENCIA(4),
    ALTA(24),
    NORMAL(72);

    private final int horasObjetivo;

    Prioridad(int horasObjetivo) {
        this.horasObjetivo = horasObjetivo;
    }

    public int horasObjetivo() {
        return horasObjetivo;
    }

    /** El reloj corre desde que se crea el reporte principal. */
    public Instant venceEn(Instant creadoEn) {
        return creadoEn.plus(Duration.ofHours(horasObjetivo));
    }

    public boolean esMasUrgenteQue(Prioridad otra) {
        return this.ordinal() < otra.ordinal();
    }

    public static Prioridad masUrgente(Prioridad a, Prioridad b) {
        return a.esMasUrgenteQue(b) ? a : b;
    }
}
