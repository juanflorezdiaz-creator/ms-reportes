-- V3: orden activa del reporte (sagas con ms-operaciones) e índices para las consultas del operador y el supervisor.

-- Orden de ms-operaciones que tiene el reporte mientras está PROGRAMADO o REPARADO (RutaAsignada). Sirve para
-- ignorar eventos de una orden vieja: por ejemplo, un OrdenCancelada de una orden que ya no es la del reporte.
-- No es una llave foránea: la orden vive en db-operaciones.
ALTER TABLE reporte ADD COLUMN orden_id BIGINT;

-- Bandeja del operador (Query 5): principales en RECIBIDO con la luminaria pendiente de identificar.
CREATE INDEX reporte_sin_luminaria_idx ON reporte (creado_en)
    WHERE tipo = 'PRINCIPAL' AND luminaria_id IS NULL AND estado = 'RECIBIDO';

-- Filtro por zona (Query 4) y búsqueda por dirección o barrio (Query 2).
CREATE INDEX reporte_zona_idx ON reporte (zona_id);
CREATE INDEX poste_direccion_idx ON poste (lower(direccion));
