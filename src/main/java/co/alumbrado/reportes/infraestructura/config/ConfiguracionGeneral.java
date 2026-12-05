package co.alumbrado.reportes.infraestructura.config;

import co.alumbrado.reportes.aplicacion.Fechas;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.random.RandomGenerator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ConfiguracionGeneral {

    /** Un reloj inyectable permite probar las reglas de tiempo (reincidencia, vencimientos). */
    @Bean
    Clock reloj() {
        return Clock.system(Fechas.ZONA);
    }

    /** Generador criptográfico: los radicados no deben poder adivinarse (RF-04). */
    @Bean
    RandomGenerator generadorRadicados() {
        return new SecureRandom();
    }
}
