# Comandos comunes (guía 10): los mismos nombres en todos los microservicios del proyecto.
# Solo necesita Docker y make. Ejecute "make" para ver la ayuda.

IMAGEN   ?= ms-reportes:local
MAVEN    := maven:3.9-eclipse-temurin-21
RED      := ms-reportes_default

-include .env
export

.DEFAULT_GOAL := ayuda
.PHONY: ayuda start stop build clean test logs migrate recargar psql redis-cli evento

ayuda: ## Muestra esta ayuda
	@grep -hE '^[a-z-]+:.*## ' $(firstword $(MAKEFILE_LIST)) | awk 'BEGIN {FS = ":.*## "}; {printf "  make %-10s %s\n", $$1, $$2}'

.env:
	cp .env.ejemplo .env

start: .env ## Levanta el servicio con su base, Redis y S3 (las migraciones corren al arrancar)
	docker compose up -d --build
	@echo "ms-reportes en http://localhost:8080  (curl localhost:8080/health)"

stop: ## Detiene los contenedores sin borrar los datos
	docker compose down

build: ## Construye la imagen de producción
	docker build --target produccion -t $(IMAGEN) .

clean: ## Borra contenedores, volúmenes (datos) y la carpeta target
	docker compose down -v --remove-orphans
	docker run --rm -v "$(CURDIR)":/app -w /app alpine rm -rf target

test: ## Corre todas las pruebas con cobertura dentro de Docker (Testcontainers levanta PostGIS y Redis)
	docker run --rm -v "$(CURDIR)":/app -v ms-reportes-m2:/root/.m2 \
	  -v /var/run/docker.sock:/var/run/docker.sock \
	  -e MAVEN_OPTS=-Djava.net.preferIPv4Stack=true -e TESTCONTAINERS_RYUK_DISABLED=true -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal --add-host=host.docker.internal:host-gateway \
	  -w /app $(MAVEN) mvn -B verify
	@echo "Cobertura: target/site/jacoco/index.html"

logs: ## Sigue los logs del servicio
	docker compose logs -f ms-reportes

migrate: .env ## Aplica las migraciones Flyway sin arrancar el servicio
	docker compose up -d --wait db-reportes
	docker run --rm --network $(RED) -v "$(CURDIR)/src/main/resources/db":/flyway/sql:ro flyway/flyway:10 \
	  -url=jdbc:postgresql://db-reportes:5432/reportes -user=reportes -password="$(DB_REPORTES_PASSWORD)" \
	  -locations=filesystem:/flyway/sql/migration,filesystem:/flyway/sql/datos-prueba migrate

recargar: ## Recompila dentro del contenedor; devtools reinicia la app en un par de segundos
	docker compose exec ms-reportes mvn -B -q compile

psql: ## Abre una consola SQL en db-reportes
	docker compose exec db-reportes psql -U reportes -d reportes

redis-cli: ## Abre redis-cli (por ejemplo: XRANGE eventos.reportes - +)
	docker compose exec redis-eventos redis-cli

evento: ## Publica un evento de prueba de ms-operaciones: make evento E="ruta 1 100"
	./dev/eventos/publicar.sh $(E)
