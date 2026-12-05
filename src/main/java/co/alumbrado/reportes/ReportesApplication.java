package co.alumbrado.reportes;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** ms-reportes: fuente de verdad del estado del reporte y del catálogo de luminarias. */
@SpringBootApplication
@EnableScheduling
public class ReportesApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReportesApplication.class, args);
    }
}
