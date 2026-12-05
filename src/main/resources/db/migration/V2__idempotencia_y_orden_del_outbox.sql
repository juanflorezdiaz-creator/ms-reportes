-- V2: respuestas guardadas por Idempotency-Key y orden estable del outbox.

-- Un reintento con la misma Idempotency-Key devuelve la misma respuesta en vez de crear otro reporte.
-- Las claves viejas se pueden borrar: después de 7 días ya no llegan reintentos.
CREATE TABLE idempotencia (
    clave        UUID        NOT NULL,
    operacion    VARCHAR(40) NOT NULL,
    huella       CHAR(64)    NOT NULL,            -- SHA-256 de la petición: misma clave con otros datos es 409
    codigo_http  INT         NOT NULL,
    respuesta    JSONB       NOT NULL,
    creado_en    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (clave, operacion)
);
CREATE INDEX idempotencia_creado_idx ON idempotencia (creado_en);

-- Los eventos de una misma transacción comparten creado_en (now() es fijo en la transacción) y el id es un
-- UUID al azar, así que ninguno de los dos sirve para ordenar. La secuencia garantiza que el publicador
-- envíe los eventos en el orden en que se guardaron (por ejemplo, ReporteRegistrado antes que ReportePriorizado).
ALTER TABLE outbox ADD COLUMN secuencia BIGSERIAL;
DROP INDEX outbox_pendientes_idx;
CREATE INDEX outbox_pendientes_idx ON outbox (secuencia) WHERE publicado_en IS NULL;
