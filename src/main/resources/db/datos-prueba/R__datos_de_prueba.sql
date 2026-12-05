-- Catálogo de prueba para desarrollo y pruebas automáticas. Solo se carga con el perfil dev
-- (spring.flyway.locations incluye db/datos-prueba). Es repetible: Flyway la vuelve a correr si cambia, y cada
-- INSERT ignora lo que ya existe, así que nunca duplica ni borra datos.
--
-- Coordenadas alrededor de la Calle 5 con Carrera 38 (Cali). Distancias aproximadas desde P-0381:
--   P-0382 a 17 m (norte), P-0383 a 20 m (oeste), P-0384 a 89 m, P-0385 a 208 m, P-0390 y P-0391 en otra zona.

INSERT INTO zona (codigo, nombre, geom) VALUES
  ('C19', 'Comuna 19', ST_GeomFromText('MULTIPOLYGON(((-76.540 3.425, -76.515 3.425, -76.515 3.445, -76.540 3.445, -76.540 3.425)))', 4326)),
  ('C02', 'Comuna 2',  ST_GeomFromText('MULTIPOLYGON(((-76.540 3.445, -76.515 3.445, -76.515 3.465, -76.540 3.465, -76.540 3.445)))', 4326))
ON CONFLICT (codigo) DO NOTHING;

INSERT INTO poste (codigo, ubicacion, direccion, barrio, zona_id)
SELECT v.codigo, ST_SetSRID(ST_MakePoint(v.lon, v.lat), 4326)::geography, v.direccion, v.barrio, z.id
FROM (VALUES
  ('P-0381', 3.43720, -76.52250, 'Calle 5 # 38-20',  'San Fernando', 'C19'),
  ('P-0382', 3.43735, -76.52250, 'Calle 5 # 38-40',  'San Fernando', 'C19'),
  ('P-0383', 3.43720, -76.52268, 'Calle 5 # 37-90',  'San Fernando', 'C19'),
  ('P-0384', 3.43800, -76.52250, 'Calle 6 # 38-15',  'San Fernando', 'C19'),
  ('P-0385', 3.43900, -76.52300, 'Calle 7 # 38-02',  'San Fernando', 'C19'),
  ('P-0390', 3.45000, -76.53000, 'Avenida 4N # 10-30', 'Granada',    'C02'),
  ('P-0391', 3.45020, -76.53000, 'Avenida 4N # 10-50', 'Granada',    'C02')
) AS v (codigo, lat, lon, direccion, barrio, zona)
JOIN zona z ON z.codigo = v.zona
ON CONFLICT (codigo) DO NOTHING;

INSERT INTO luminaria (poste_id, codigo, tipo)
SELECT p.id, v.codigo, v.tipo
FROM (VALUES
  ('P-0381', 'LUM-0381-A', 'LED'),
  ('P-0381', 'LUM-0381-B', 'LED'),
  ('P-0382', 'LUM-0382-A', 'SODIO'),
  ('P-0383', 'LUM-0383-A', 'LED'),
  ('P-0384', 'LUM-0384-A', 'LED'),
  ('P-0385', 'LUM-0385-A', 'SODIO'),
  ('P-0390', 'LUM-0390-A', 'LED'),
  ('P-0391', 'LUM-0391-A', 'LED')
) AS v (poste, codigo, tipo)
JOIN poste p ON p.codigo = v.poste
ON CONFLICT (codigo) DO NOTHING;
