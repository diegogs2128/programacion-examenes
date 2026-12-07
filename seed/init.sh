#!/bin/sh
set -eu

ENDPOINT="${DYNAMODB_ENDPOINT:-http://dynamodb-local:8000}"

cd "$(dirname "$0")"

export AWS_ACCESS_KEY_ID="${AWS_ACCESS_KEY_ID:-local}"
export AWS_SECRET_ACCESS_KEY="${AWS_SECRET_ACCESS_KEY:-local}"
export AWS_DEFAULT_REGION="${AWS_DEFAULT_REGION:-us-east-1}"
export AWS_PAGER=""

ddb() {
  aws dynamodb "$@" --endpoint-url "$ENDPOINT" --output text
}

echo "Esperando a DynamoDB Local en $ENDPOINT ..."
intentos=0
until ddb list-tables >/dev/null 2>&1; do
  intentos=$((intentos + 1))
  if [ "$intentos" -ge 30 ]; then
    echo "DynamoDB Local no respondio despues de 30 intentos." >&2
    exit 1
  fi
  sleep 1
done

crear_tabla() {
  nombre="$1"
  shift
  if ddb describe-table --table-name "$nombre" >/dev/null 2>&1; then
    echo "Tabla $nombre: ya existe"
  else
    ddb create-table --table-name "$nombre" --billing-mode PAY_PER_REQUEST "$@" >/dev/null
    echo "Tabla $nombre: creada"
  fi
}

crear_tabla Catalogos \
  --attribute-definitions AttributeName=tipo,AttributeType=S AttributeName=id,AttributeType=S \
  --key-schema AttributeName=tipo,KeyType=HASH AttributeName=id,KeyType=RANGE

crear_tabla Examenes \
  --attribute-definitions AttributeName=id,AttributeType=S AttributeName=sedeId,AttributeType=S AttributeName=fechaHora,AttributeType=S \
  --key-schema AttributeName=id,KeyType=HASH \
  --global-secondary-indexes '[{"IndexName":"sede-fecha-index","KeySchema":[{"AttributeName":"sedeId","KeyType":"HASH"},{"AttributeName":"fechaHora","KeyType":"RANGE"}],"Projection":{"ProjectionType":"ALL"}}]'

crear_tabla ExamenesAgenda \
  --attribute-definitions AttributeName=agendaId,AttributeType=S \
  --key-schema AttributeName=agendaId,KeyType=HASH

ddb batch-write-item --request-items file://catalogos.json >/dev/null
echo "Catalogos cargados: sedes, grados y cursos."
echo "DynamoDB Local listo."
