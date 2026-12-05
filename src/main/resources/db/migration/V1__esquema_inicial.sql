-- V1: esquema inicial de db-reportes. Viene de deploy/db/reportes/01-esquema.sql del repositorio
-- alumbrado-publico-microservicios; desde ahora este servicio es su único dueño (guía 7).
-- Base de datos de ms-reportes (db-reportes). PostgreSQL 16 + PostGIS.
-- Fuente de verdad del estado público del reporte y del catálogo de luminarias.

CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Catálogo ---------------------------------------------------------------

CREATE TABLE zona (
    id      SERIAL PRIMARY KEY,
    codigo  VARCHAR(20) NOT NULL UNIQUE,
    nombre  VARCHAR(80) NOT NULL UNIQUE,
    geom    GEOMETRY(MultiPolygon, 4326) NOT NULL
);
CREATE INDEX zona_geom_idx ON zona USING GIST (geom);

CREATE TABLE poste (
    id         BIGSERIAL PRIMARY KEY,
    codigo     VARCHAR(30) NOT NULL UNIQUE,
    ubicacion  GEOGRAPHY(Point, 4326) NOT NULL,
    direccion  VARCHAR(150),
    barrio     VARCHAR(80),
    zona_id    INT NOT NULL REFERENCES zona(id)
);
CREATE INDEX poste_ubicacion_idx ON poste USING GIST (ubicacion);
CREATE INDEX poste_barrio_idx ON poste (barrio);

CREATE TABLE luminaria (
    id        BIGSERIAL PRIMARY KEY,
    poste_id  BIGINT NOT NULL REFERENCES poste(id),
    codigo    VARCHAR(30) NOT NULL UNIQUE,
    tipo      VARCHAR(30) NOT NULL,          -- LED, SODIO, etc.
    activa    BOOLEAN NOT NULL DEFAULT TRUE
);

-- Reportes ---------------------------------------------------------------

CREATE TABLE reporte (
    id                     BIGSERIAL PRIMARY KEY,
    radicado               VARCHAR(20) NOT NULL UNIQUE,      -- AP-2026-7F3K9Q, no consecutivo
    tipo                   VARCHAR(10) NOT NULL CHECK (tipo IN ('PRINCIPAL', 'VINCULADO')),
    principal_id           BIGINT REFERENCES reporte(id),
    luminaria_id           BIGINT REFERENCES luminaria(id),  -- nulo: pendiente de identificar
    ubicacion              GEOGRAPHY(Point, 4326) NOT NULL,
    zona_id                INT REFERENCES zona(id),
    tipo_falla             VARCHAR(20) NOT NULL CHECK (tipo_falla IN
                             ('APAGADA', 'INTERMITENTE', 'ENCENDIDA_DE_DIA', 'POSTE_CAIDO', 'CABLES_EXPUESTOS', 'CHISPAS', 'OTRA')),
    descripcion            VARCHAR(500),
    canal                  VARCHAR(10) NOT NULL CHECK (canal IN ('WEB', 'MOVIL', 'TELEFONO', 'PRESENCIAL')),
    prioridad              VARCHAR(10) CHECK (prioridad IN ('EMERGENCIA', 'ALTA', 'NORMAL')),
    vence_en               TIMESTAMPTZ,
    estado                 VARCHAR(12) CHECK (estado IN ('RECIBIDO', 'PROGRAMADO', 'REPARADO', 'CERRADO', 'ANULADO')),
    novedad                VARCHAR(200),                     -- por ejemplo "En espera de material"
    motivo_anulacion       VARCHAR(30),
    reincidencia_de        BIGINT REFERENCES reporte(id),
    clave_foto_referencia  VARCHAR(200),
    creado_por             VARCHAR(60),                      -- id del operador; nulo si lo radicó el ciudadano
    version                INT NOT NULL DEFAULT 0,
    creado_en              TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Solo el principal tiene estado y prioridad; el vinculado siempre apunta a otro reporte.
    -- Que ese otro reporte sea PRINCIPAL lo valida ms-reportes en la misma transacción del vínculo.
    CONSTRAINT reporte_principal_ck CHECK (
        (tipo = 'PRINCIPAL' AND principal_id IS NULL AND estado IS NOT NULL AND prioridad IS NOT NULL)
     OR (tipo = 'VINCULADO' AND principal_id IS NOT NULL AND principal_id <> id AND estado IS NULL AND prioridad IS NULL)
    )
);
CREATE INDEX reporte_ubicacion_idx ON reporte USING GIST (ubicacion);
CREATE INDEX reporte_estado_zona_idx ON reporte (estado, zona_id) WHERE tipo = 'PRINCIPAL';
CREATE INDEX reporte_principal_idx ON reporte (principal_id);
-- Una luminaria no puede tener dos reportes principales activos al mismo tiempo.
CREATE UNIQUE INDEX reporte_un_activo_por_luminaria
    ON reporte (luminaria_id)
    WHERE tipo = 'PRINCIPAL' AND luminaria_id IS NOT NULL AND estado IN ('RECIBIDO', 'PROGRAMADO', 'REPARADO');

-- Datos personales separados del reporte (Ley 1581): se borran 6 meses después del cierre.
CREATE TABLE contacto_reportante (
    reporte_id              BIGINT PRIMARY KEY REFERENCES reporte(id) ON DELETE CASCADE,
    telefono                VARCHAR(20),
    correo                  VARCHAR(120),
    acepta_avisos           BOOLEAN NOT NULL DEFAULT FALSE,
    acepto_tratamiento_en   TIMESTAMPTZ NOT NULL,
    eliminar_despues_de     TIMESTAMPTZ
);

-- Historial inmutable: quién, cuándo y por qué (RF-12, RNF-07).
CREATE TABLE historial_estado (
    id                BIGSERIAL PRIMARY KEY,
    reporte_id        BIGINT NOT NULL REFERENCES reporte(id),
    estado_anterior   VARCHAR(12),
    estado_nuevo      VARCHAR(12) NOT NULL,
    motivo            VARCHAR(200),
    actor_id          VARCHAR(60) NOT NULL,          -- usuario o 'sistema'
    actor_rol         VARCHAR(20) NOT NULL,
    evento_origen_id  UUID,                          -- evento que causó el cambio, si vino de otro servicio
    ocurrido_en       TIMESTAMPTZ NOT NULL,          -- cuándo pasó en la realidad
    registrado_en     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX historial_reporte_idx ON historial_estado (reporte_id, registrado_en);

-- Mensajería confiable (ADR-0009) ------------------------------------------

CREATE TABLE outbox (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),   -- se usa como event_id
    tipo           VARCHAR(60) NOT NULL,
    entidad_id     BIGINT NOT NULL,
    sobre          JSONB NOT NULL,
    creado_en      TIMESTAMPTZ NOT NULL DEFAULT now(),
    publicado_en   TIMESTAMPTZ
);
CREATE INDEX outbox_pendientes_idx ON outbox (creado_en) WHERE publicado_en IS NULL;

CREATE TABLE evento_procesado (
    event_id      UUID PRIMARY KEY,
    procesado_en  TIMESTAMPTZ NOT NULL DEFAULT now()
);
