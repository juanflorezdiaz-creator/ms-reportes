package co.alumbrado.reportes.aplicacion;

import java.util.Optional;
import java.util.UUID;

/** Respuestas guardadas por Idempotency-Key, para que un reintento no cree otro reporte. */
public interface IdempotenciaRepositorio {

    Optional<RespuestaGuardada> buscar(UUID clave, String operacion);

    void guardar(UUID clave, String operacion, String huella, int codigoHttp, String cuerpo);

    record RespuestaGuardada(String huella, int codigoHttp, String cuerpo) {
    }
}
