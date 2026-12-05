package co.alumbrado.reportes.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RadicadoTest {

    @Test
    void generaRadicadosConElFormatoDelGlosario() {
        Radicado r = Radicado.generar(2026, new Random(7));
        assertTrue(Radicado.esValido(r.valor()), r.valor());
        assertTrue(r.valor().startsWith("AP-2026-"));
        assertEquals(14, r.valor().length());
    }

    @Test
    void noUsaLetrasQueSeConfundenAlDictar() {
        Random azar = new Random(1);
        for (int i = 0; i < 2_000; i++) {
            String sufijo = Radicado.generar(2026, azar).valor().substring(8);
            assertFalse(sufijo.contains("I") || sufijo.contains("O"), sufijo);
        }
    }

    @Test
    void noEsConsecutivo() {
        Random azar = new Random(3);
        Set<String> vistos = new HashSet<>();
        for (int i = 0; i < 1_000; i++) {
            vistos.add(Radicado.generar(2026, azar).valor());
        }
        assertTrue(vistos.size() > 990, "demasiadas colisiones: " + vistos.size());
        assertNotEquals(Radicado.generar(2026, new Random(10)), Radicado.generar(2026, new Random(11)));
    }

    @Test
    void rechazaFormatosInvalidos() {
        assertFalse(Radicado.esValido("sin-luminaria"));
        assertFalse(Radicado.esValido("AP-26-7F3K9Q"));
        assertFalse(Radicado.esValido("ap-2026-7f3k9q"));
        assertFalse(Radicado.esValido(null));
        ErrorDeNegocio e = assertThrows(ErrorDeNegocio.class, () -> new Radicado("lote"));
        assertEquals(ErrorDeNegocio.Tipo.DATOS_INVALIDOS, e.tipo());
    }
}
