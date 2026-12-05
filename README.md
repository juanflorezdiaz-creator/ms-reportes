# ms-reportes

Microservicio del **Sistema Integral de Gestión y Reporte de Alumbrado Público**. Es la fuente de verdad del **reporte** y de su estado público, y el dueño del catálogo de zonas, postes y luminarias.

- **Stack:** Java 21, Spring Boot 3, PostgreSQL 16 + PostGIS (`db-reportes`), Redis Streams (`redis-eventos`), S3.
- **Contrato:** [`docs/api.yml`](docs/api.yml) (OpenAPI 3.0). Para verlo, pegarlo en <https://editor.swagger.io>.
- **Documentación del sistema:** repositorio `alumbrado-publico-microservicios` (glosario, modelo de dominio, ADRs, catálogo de eventos y sagas). Su `deploy/docker-compose.yml` es el proyecto paraguas que levanta todos los servicios.

## Requisitos

Solo **Docker** (con Docker Compose v2) y **make**. No hace falta instalar Java ni Maven: todo corre en contenedores (guía 1 del capítulo 8).

## Comandos

| Comando | Qué hace |
|---|---|
| `make start` | Crea `.env` desde `.env.ejemplo` si no existe y levanta el servicio con su base, Redis y S3. Las migraciones corren al arrancar. |
| `make stop` | Detiene los contenedores sin borrar los datos. |
| `make logs` | Sigue los logs del servicio. |
| `make recargar` | Recompila dentro del contenedor; devtools reinicia la app en un par de segundos (recarga en caliente). |
| `make test` | Corre todas las pruebas con cobertura (`target/site/jacoco/index.html`). |
| `make build` | Construye la imagen de producción `ms-reportes:local`. |
| `make migrate` | Aplica las migraciones Flyway sin arrancar el servicio. |
| `make clean` | Borra contenedores, volúmenes (datos) y la carpeta `target`. |
| `make psql` / `make redis-cli` | Consolas de la base y de Redis. |

Puertos en el computador: servicio `8080`, PostgreSQL `5433` (DBeaver), Redis `6380` (RedisInsight), S3 `8333`.

## Qué está implementado

| Operación | Origen | Estado |
|---|---|---|
| `GET /luminarias/cercanas` | Query 1 · JS 1.1 | ✔ |
| `POST /reportes` | Action 1 · JS 1.1, JS 2.1 | ✔ radicado, vinculación, prioridad, reincidencia, contacto, idempotencia y eventos |
| `GET /reportes/{radicado}` | Query 3 · JS 1.2 | ✔ |
| `POST /reportes/fotos/url` | Action 18 · JS 1.1 | ✔ |
| `GET /ping`, `GET /health` | ADR-0016 | ✔ |
| Resto de `docs/api.yml` (buscar por referencia, filtrar, bandeja sin luminaria, vincular, desvincular, identificar luminaria, anular, reclasificar, zonas, lote, importar catálogo) | JS 2.2, JS 4.2, JS 6.1 | Pendiente |
| Consumidor de `eventos.operaciones` (programar, reparar, cerrar, reabrir) | Sagas 1 a 6 | Pendiente |

## Probar a mano

Con `make start` corriendo (el perfil `dev` carga un catálogo de prueba alrededor de la Calle 5 con Carrera 38 de Cali):

```bash
# 1. Luminarias a 30 m del punto
curl "localhost:8080/luminarias/cercanas?lat=3.4372&lon=-76.5225"

# 2. Registrar una falla en LUM-0381-A (la primera queda PRINCIPAL, las siguientes VINCULADO)
curl -X POST localhost:8080/reportes -H "Content-Type: application/json" \
  -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
  -d '{"ubicacion": {"lat": 3.4372, "lon": -76.5225}, "tipo_falla": "APAGADA", "canal": "MOVIL",
       "eleccion": "luminaria_confirmada", "luminaria_codigo": "LUM-0381-A"}'

# 3. Consultar el radicado que devolvió el paso 2
curl localhost:8080/reportes/AP-2026-XXXXXX

# 4. Canal asistido: lo registra un operador (el BFF pone estas cabeceras; ver ADR-0016)
curl -X POST localhost:8080/reportes -H "Content-Type: application/json" \
  -H "X-Usuario-Id: op-7" -H "X-Usuario-Rol: OPERADOR" \
  -d '{"ubicacion": {"lat": 3.43, "lon": -76.53}, "tipo_falla": "POSTE_CAIDO", "canal": "TELEFONO", "eleccion": "no_se"}'

# 5. Ver los eventos publicados
make redis-cli   # y dentro: XRANGE eventos.reportes - +
```

## Cómo está organizado el código

```
src/main/java/co/alumbrado/reportes/
├── dominio/          Reglas del negocio en Java puro, sin Spring: Radicado, Prioridad, ReglasRegistro…
├── aplicacion/       Casos de uso (RegistrarFalla, ConsultarRadicado…) y las interfaces que necesitan
├── infraestructura/  Implementaciones: JDBC + PostGIS, outbox → Redis Streams, S3, configuración
├── api/              Controladores REST, DTOs, identidad por cabeceras y errores {codigo, mensaje, detalle}
└── salud/            /ping y /health
src/main/resources/db/
├── migration/        Migraciones Flyway versionadas: V1 esquema, V2 idempotencia y orden del outbox
└── datos-prueba/     Catálogo de prueba (repetible, solo en el perfil dev)
```

Las dependencias van hacia adentro: `api` e `infraestructura` dependen de `aplicacion`, y esta de `dominio`. Por eso las reglas del dominio se prueban sin base de datos ni Spring.

## Eventos que publica

Stream `eventos.reportes` de `redis-eventos` (ADR-0009). Cada mensaje tiene dos campos: `tipo` y `sobre`, el JSON completo con el sobre común del catálogo de eventos (`event_id`, `tipo`, `version_esquema`, `entidad_id`, `version_entidad`, `ocurrido_en`, `registrado_en`, `actor_id`, `actor_rol`, `correlation_id`, `causation_id`, `payload`).

| Evento | Cuándo |
|---|---|
| `ReporteRegistrado` | Se guarda un reporte, principal o vinculado |
| `ReportePriorizado` | Un vinculado sube la prioridad de su principal (5 o más vinculados, o riesgo eléctrico) |

Los eventos se guardan en la tabla `outbox` en la misma transacción que el reporte, y un publicador los pasa al stream cada segundo, en orden. La entrega es *al menos una vez*: los consumidores descartan repetidos por `event_id`.

## Decisiones de este servicio

- **SQL explícito con `JdbcClient` en vez de JPA.** Casi todas las consultas son geográficas (PostGIS) o necesitan bloqueos explícitos (`FOR UPDATE` sobre la luminaria para que dos personas no creen dos principales a la vez). Con SQL a la vista eso queda claro y se prueba contra la base real. Esto cambia lo que dice `stack-tecnologico.md` (JPA + Hibernate Spatial) y conviene anotarlo en el repositorio de alumbrado.
- **Datos de prueba como migración repetible (`R__`) en una carpeta aparte.** Una `V3` con datos de prueba chocaría con la primera migración real que se agregue después; la `R__` solo se carga en el perfil `dev` y nunca llega a producción.
- **El ciudadano sin sesión no ve radicados ajenos.** En `GET /luminarias/cercanas` ve `tiene_principal_activo`, pero `radicado_principal` solo aparece con sesión de operador o supervisor. El radicado es la llave para consultar un reporte (RF-04).
- **Identidad por cabeceras** `X-Usuario-Id`, `X-Usuario-Rol` y `X-Correlation-Id`, puestas por el BFF (ADR-0016). El servicio no valida tokens; no debe publicarse fuera de la red de Docker.
- **Pendiente de dominio:** la prioridad ALTA por "tramo oscuro" (3 o más luminarias contiguas apagadas en la misma vía) necesita que el catálogo guarde la vía y el orden de cada luminaria.

## Variables de entorno

| Variable | Para qué | Valor en desarrollo |
|---|---|---|
| `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` | Conexión a `db-reportes` | `jdbc:postgresql://db-reportes:5432/reportes` |
| `EVENTOS_REDIS_URL` | Redis de eventos | `redis://redis-eventos:6379` |
| `S3_ENDPOINT` | S3 dentro de la red de Docker | `http://s3:8333` |
| `S3_ENDPOINT_PUBLICO` | S3 como lo ve el navegador o el teléfono (URLs firmadas) | `http://localhost:8333` |
| `S3_ACCESS_KEY`, `S3_SECRET_KEY`, `S3_BUCKET`, `S3_REGION` | Credenciales y bucket | ver `.env.ejemplo` |
| `SPRING_PROFILES_ACTIVE` | `dev` agrega el catálogo de prueba | `dev` |

## Flujo de trabajo

Todo cambio entra por una rama `feature/...` y un pull request. La rama `main` está protegida: el job `ci` (compilar y probar) tiene que pasar antes de fusionar (guía 9).
