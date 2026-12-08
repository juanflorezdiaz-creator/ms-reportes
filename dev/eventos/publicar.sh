#!/usr/bin/env bash
# Publica en eventos.operaciones un evento de prueba, como lo haría ms-operaciones, para trabajar ms-reportes solo.
# REPORTE es el id del reporte en db-reportes (make psql: SELECT id, radicado, estado FROM reporte;).
#   dev/eventos/publicar.sh ruta        REPORTE ORDEN            RutaAsignada: el reporte pasa a PROGRAMADO
#   dev/eventos/publicar.sh sinreparar  REPORTE ORDEN [MOTIVO]   VisitaSinReparacion (FALTA_MATERIAL por defecto)
#   dev/eventos/publicar.sh reprogramada REPORTE ORDEN           OrdenReprogramada: quita la novedad
#   dev/eventos/publicar.sh reparada    REPORTE ORDEN [VISITA]   ReparacionRegistrada: pasa a REPARADO
#   dev/eventos/publicar.sh aprobada    REPORTE ORDEN [VISITA]   CierreAprobado: pasa a CERRADO
#   dev/eventos/publicar.sh rechazada   REPORTE ORDEN [VISITA]   CierreRechazado: vuelve a PROGRAMADO
#   dev/eventos/publicar.sh retirada    REPORTE ORDEN            OrdenCancelada RETIRADA_POR_SUPERVISOR: vuelve a RECIBIDO
set -euo pipefail

uuid() { cat /proc/sys/kernel/random/uuid; }
ahora() { date +%Y-%m-%dT%H:%M:%S%:z; }

tipo="${1:?Uso: publicar.sh ruta|sinreparar|reprogramada|reparada|aprobada|rechazada|retirada REPORTE ORDEN [...]}"
reporte="${2:?Falta el id del reporte}"
orden="${3:?Falta el id de la orden}"
visita="${4:-1}"
actor="sup-1"; rol="SUPERVISOR"; entidad="$orden"

case "$tipo" in
  ruta)
    evento="RutaAsignada"; entidad=1
    payload="{\"ruta_id\": 1, \"cuadrilla_id\": 1, \"fecha\": \"$(date +%F)\", \"ordenes\": [{\"orden_id\": $orden, \"reporte_id\": $reporte, \"posicion\": 1}]}" ;;
  sinreparar)
    evento="VisitaSinReparacion"; actor="tec-1"; rol="TECNICO"
    payload="{\"orden_id\": $orden, \"reporte_id\": $reporte, \"visita_id\": 1, \"motivo\": \"${4:-FALTA_MATERIAL}\"}" ;;
  reprogramada)
    evento="OrdenReprogramada"
    payload="{\"orden_id\": $orden, \"reporte_id\": $reporte, \"ruta_id\": 1}" ;;
  reparada)
    evento="ReparacionRegistrada"; actor="tec-1"; rol="TECNICO"
    payload="{\"orden_id\": $orden, \"reporte_id\": $reporte, \"visita_id\": $visita, \"tecnico_id\": \"tec-1\", \"claves_evidencia\": [], \"alertas\": []}" ;;
  aprobada)
    evento="CierreAprobado"; actor="aud-1"; rol="AUDITOR"
    payload="{\"orden_id\": $orden, \"reporte_id\": $reporte, \"visita_id\": $visita, \"auditor_id\": \"aud-1\"}" ;;
  rechazada)
    evento="CierreRechazado"; actor="aud-1"; rol="AUDITOR"
    payload="{\"orden_id\": $orden, \"reporte_id\": $reporte, \"visita_id\": $visita, \"auditor_id\": \"aud-1\", \"observacion\": \"Foto sin el poste\"}" ;;
  retirada)
    evento="OrdenCancelada"
    payload="{\"orden_id\": $orden, \"reporte_id\": $reporte, \"motivo\": \"RETIRADA_POR_SUPERVISOR\"}" ;;
  *) echo "Tipo desconocido: $tipo" >&2; exit 1 ;;
esac

sobre=$(cat <<JSON
{"event_id": "$(uuid)", "tipo": "$evento", "version_esquema": 1, "entidad_id": $entidad, "version_entidad": 0,
 "ocurrido_en": "$(ahora)", "registrado_en": "$(ahora)", "actor_id": "$actor", "actor_rol": "$rol",
 "correlation_id": "$(uuid)", "causation_id": null, "payload": $payload}
JSON
)
docker compose exec -T redis-eventos redis-cli XADD eventos.operaciones '*' tipo "$evento" sobre "$sobre" > /dev/null
echo "Publicado $evento (reporte $reporte, orden $orden) en eventos.operaciones"
