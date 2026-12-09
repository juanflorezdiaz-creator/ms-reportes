package co.alumbrado.reportes.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ReferenciaDireccionTest {

    @Test
    void normalizaComoLaBusquedaEnSql() {
        assertThat(ReferenciaDireccion.normalizar("Calle 5 # 38-20")).isEqualTo("calle 5 38 20");
        assertThat(ReferenciaDireccion.normalizar("Cl. 5 #38-20 ")).isEqualTo("calle 5 38 20");
        assertThat(ReferenciaDireccion.normalizar("Cra 38 No. 5-10")).isEqualTo("carrera 38 5 10");
        assertThat(ReferenciaDireccion.normalizar("  San Fernándo ")).isEqualTo("san fernando");
        assertThat(ReferenciaDireccion.normalizar(null)).isEmpty();
    }

    @Test
    void unCruceDaLosDosPrefijosPosibles() {
        ReferenciaDireccion.Cruce c = ReferenciaDireccion.cruce("Calle 5 con Carrera 38");
        assertThat(c.prefijo1()).isEqualTo("calle 5 38 ");
        assertThat(c.prefijo2()).isEqualTo("carrera 38 5 ");
        assertThat(ReferenciaDireccion.cruce("cl 5&kr 38")).isEqualTo(c);
        assertThatThrownBy(() -> ReferenciaDireccion.cruce("Calle 5"))
                .isInstanceOf(ErrorDeNegocio.class)
                .hasMessageContaining("dos vías");
    }

    @Test
    void escapaLosComodinesDeLike() {
        assertThat(ReferenciaDireccion.escaparLike("a%b_c")).isEqualTo("a\\%b\\_c");
    }
}
