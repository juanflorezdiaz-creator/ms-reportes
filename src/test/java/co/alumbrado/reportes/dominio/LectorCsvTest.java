package co.alumbrado.reportes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class LectorCsvTest {

    @Test
    void leeComillasSaltosDeLineaYFilasVacias() {
        LectorCsv.Contenido c = LectorCsv.leer("﻿Poste_Codigo,direccion\r\nP-1,\"Calle 5, # 38-20\"\r\n\r\nP-2,\"Dice \"\"hola\"\"\notra línea\"\n");
        assertThat(c.separador()).isEqualTo(',');
        assertThat(c.encabezado()).containsExactly("poste_codigo", "direccion");
        assertThat(c.filas()).hasSize(2);
        assertThat(c.filas().get(0).numero()).isEqualTo(2);
        assertThat(c.filas().get(0).campos()).isEqualTo(List.of("P-1", "Calle 5, # 38-20"));
        assertThat(c.filas().get(1).numero()).isEqualTo(4);
        assertThat(c.filas().get(1).campos().get(1)).isEqualTo("Dice \"hola\"\notra línea");
    }

    @Test
    void aceptaPuntoYComaComoLoExportaExcel() {
        LectorCsv.Contenido c = LectorCsv.leer("poste_codigo;lat\nP-1;3,4372\n");
        assertThat(c.separador()).isEqualTo(';');
        assertThat(c.filas().get(0).campos()).containsExactly("P-1", "3,4372");
    }

    @Test
    void rechazaComillasSinCerrar() {
        assertThatThrownBy(() -> LectorCsv.leer("a,b\n\"sin cerrar,2\n"))
                .isInstanceOf(ErrorDeNegocio.class);
    }
}
