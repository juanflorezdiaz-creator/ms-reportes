package co.alumbrado.reportes.api;

import co.alumbrado.reportes.aplicacion.Identidad;
import co.alumbrado.reportes.aplicacion.ImportarCatalogo;
import co.alumbrado.reportes.dominio.ErrorDeNegocio;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Action 17: importar el catálogo (JS 6.1). */
@RestController
public class CatalogoControlador {

    private final ImportarCatalogo importar;

    public CatalogoControlador(ImportarCatalogo importar) {
        this.importar = importar;
    }

    @PostMapping(value = "/catalogo/importaciones", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Dtos.ImportacionResultado importar(@RequestParam("tipo") String tipo,
                                              @RequestPart("archivo") MultipartFile archivo, Identidad identidad) {
        if (archivo.isEmpty()) {
            throw ErrorDeNegocio.datosInvalidos("IMPORTACION_INVALIDA", "El archivo está vacío.", "archivo");
        }
        byte[] contenido;
        try {
            contenido = archivo.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el archivo subido", e);
        }
        ImportarCatalogo.Resultado r = importar.ejecutar(tipo, contenido, identidad);
        return new Dtos.ImportacionResultado(r.creados(), r.actualizados());
    }
}
