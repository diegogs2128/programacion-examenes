# Programación de exámenes

CRUD de exámenes programados por sede, grado y curso. Todo corre en local, sin cuenta de AWS.

- **Backend:** Java 21 en AWS Lambda detrás de API Gateway, emulado con AWS SAM (`sam local start-api`).
- **Datos:** DynamoDB Local en Docker.
- **Frontend:** HTML, CSS y JavaScript sin dependencias ni paso de compilación.

## Requisitos

- Docker (encendido)
- Java 21 y Maven
- AWS SAM CLI: https://docs.aws.amazon.com/es_es/serverless-application-model/latest/developerguide/install-sam-cli.html#install-sam-cli-instructions
- Python 3, solo para servir el frontend (sirve cualquier servidor de archivos estáticos)

## Levantar el proyecto desde cero

Son tres pasos, cada uno en su terminal, desde la raíz del repositorio.

### 1. Base de datos: DynamoDB Local, tablas y seed

```bash
docker compose up -d
```

Levanta DynamoDB Local en http://localhost:8000 y ejecuta `seed/init.sh`, que crea las tablas y carga
sedes, grados y cursos. Para confirmar que terminó:

```bash
docker compose logs dynamodb-init
```

La última línea debe ser `DynamoDB Local listo.`

> DynamoDB Local guarda los datos en memoria. Si el contenedor se reinicia, vuelve a ejecutar
> `docker compose up -d` para recrear las tablas y el seed.

### 2. Backend: API Gateway + Lambda

```bash
cd backend
sam build
sam local start-api
```

El API queda en http://127.0.0.1:3000. Prueba rápida:

```bash
curl http://127.0.0.1:3000/catalogos
```

- Si `sam build` falla por la versión de Java, usa `sam build --use-container` (compila dentro de Docker).
- La primera vez `sam local start-api` descarga la imagen de Lambda para Java 21 y tarda unos minutos
  en responder.
- `backend/samconfig.toml` ya conecta la Lambda a la red de DynamoDB Local y mantiene su contenedor
  encendido entre peticiones, por eso no hacen falta argumentos.

### 3. Frontend

```bash
cd frontend
python3 -m http.server 8080
```

En Windows el comando suele ser `python -m http.server 8080`. Abre http://localhost:8080.

Desde ahí se listan los exámenes de una sede en una fecha, se programan nuevos, se editan y se cancelan.

### Apagar todo

`Ctrl+C` en las terminales del backend y del frontend, y luego:

```bash
docker compose down
```

## API

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/examenes` | Programar un examen |
| `PUT` | `/examenes/{id}` | Editar fecha, hora o duración |
| `GET` | `/examenes/{id}` | Obtener un examen |
| `GET` | `/examenes?sedeId=&fecha=` | Listar los exámenes de una sede en una fecha, ordenados por hora |
| `DELETE` | `/examenes/{id}` | Cancelar el examen (cambia el estado, no lo borra) |
| `GET` | `/catalogos` | Sedes, grados y cursos del seed; lo usa el frontend para sus listas |

Ejemplo:

```bash
curl -X POST http://127.0.0.1:3000/examenes \
  -H "Content-Type: application/json" \
  -d '{"sedeId":"SEDE-01","gradoId":"GRADO-01","cursoId":"CURSO-01","fecha":"2030-03-15","horaInicio":"08:00","duracionMinutos":90}'
```

```json
{
  "id": "3f0c6c0e-5a57-4f0e-9b7e-0d6d0c1f4a11",
  "sedeId": "SEDE-01",
  "gradoId": "GRADO-01",
  "cursoId": "CURSO-01",
  "fecha": "2030-03-15",
  "horaInicio": "08:00",
  "horaFin": "09:30",
  "duracionMinutos": 90,
  "estado": "PROGRAMADO",
  "creadoEn": "2026-12-06T15:04:05Z",
  "actualizadoEn": "2026-12-06T15:04:05Z"
}
```

`PUT` recibe cualquier combinación de `fecha`, `horaInicio` y `duracionMinutos`; lo que no se envía no cambia.

Los identificadores del seed van de `SEDE-01` a `SEDE-03`, de `GRADO-01` a `GRADO-05` y de `CURSO-01`
a `CURSO-06` (ver `seed/catalogos.json`).

### Errores

Todos los errores tienen la misma forma; `errores` aparece cuando el problema es de campos concretos.

```json
{
  "codigo": "CRUCE_DE_HORARIO",
  "mensaje": "El grado ya tiene un examen de 08:00 a 09:30 en esa sede y fecha (examen 3f0c6c0e-...)."
}
```

| Estado | Códigos | Cuándo |
|---|---|---|
| 400 | `DATOS_INVALIDOS`, `JSON_INVALIDO`, `FECHA_PASADA`, `HORA_PASADA`, `SEDE_NO_EXISTE`, `GRADO_NO_EXISTE`, `CURSO_NO_EXISTE`, `CAMPO_NO_EDITABLE`, `SIN_CAMBIOS` | La solicitud no es válida |
| 404 | `EXAMEN_NO_ENCONTRADO`, `RUTA_NO_ENCONTRADA` | No existe el examen o la ruta |
| 409 | `CRUCE_DE_HORARIO`, `EXAMEN_CANCELADO`, `CONFLICTO_DE_CONCURRENCIA` | La operación choca con el estado actual |

## Reglas de negocio

Las tres del enunciado:

1. La sede, el grado y el curso deben existir.
2. No se puede programar un examen en una fecha pasada.
3. Un mismo grado de una misma sede no puede tener dos exámenes que se crucen en horario.

Las que agregué y por qué:

- **Hoy cuenta con la hora.** Programar para hoy a una hora que ya pasó también se rechaza.
- **"Hoy" es el de Lima.** Lambda corre en UTC; sin fijar la zona `America/Lima`, a partir de las
  19:00 la regla de fecha pasada usaría el día siguiente.
- **Exámenes consecutivos no se cruzan.** Uno que termina a las 09:30 y otro que empieza a las 09:30
  son válidos. El cruce se evalúa por sede y grado, sin importar el curso.
- **La edición vuelve a validar todo.** Se revisan de nuevo la fecha pasada y el cruce, sin contar al
  propio examen.
- **Un examen cancelado no se edita** (409) y deja libre su horario. Cancelar dos veces no es error.
- **Sede, grado y curso no se editan.** Si el `PUT` intenta cambiarlos responde 400 en vez de
  ignorarlo en silencio.
- **Duración entre 15 y 480 minutos**, y el examen termina el mismo día en que empieza.

## Decisiones de diseño

**Una sola Lambda con enrutador interno.** `ApiHandler` recibe todas las rutas. En local eso significa
un único contenedor encendido en lugar de uno por endpoint, y un solo arranque de la JVM.

**Capas.** `http` traduce HTTP y JSON, `servicio` contiene las reglas y `repositorio` aísla DynamoDB
detrás de interfaces. Las reglas se prueban sin base de datos.

**Modelo en DynamoDB.**

| Tabla | Clave | Uso |
|---|---|---|
| `Examenes` | `id` | Lectura por id. El índice `sede-fecha-index` (`sedeId`, `fechaHora`) resuelve el listado por sede y fecha, ya ordenado por hora. |
| `ExamenesAgenda` | `agendaId` = sede#grado#fecha | Horarios ocupados de un grado en un día, con un número de versión. |
| `Catalogos` | `tipo`, `id` | Sedes, grados y cursos del seed. |

**El cruce de horarios resiste peticiones simultáneas.** Consultar y luego escribir no basta: dos
peticiones al mismo tiempo no se verían entre sí y ambas guardarían. Por eso la agenda del grado se lee
con consistencia fuerte y se reescribe en la misma transacción que el examen, condicionada a su
versión. Si otra petición la modificó en medio, la transacción falla, se vuelve a leer y se reintenta
(hasta tres veces). La prueba de integración lanza 12 peticiones cruzadas a la vez y comprueba que
solo una se guarda.

**Tablas declaradas dos veces.** Están en `backend/template.yaml`, como corresponde a la
infraestructura, y en `seed/init.sh`, porque `sam local` no crea recursos de DynamoDB.

**CORS.** `template.yaml` lo configura en API Gateway (SAM local responde el preflight) y la Lambda
agrega las cabeceras a cada respuesta.

## Pruebas

```bash
cd backend
mvn test
```

Corre 68 pruebas unitarias de las reglas y del manejador HTTP, sin Docker ni base de datos.

Con DynamoDB Local levantado (paso 1) se suman tres pruebas de integración que recorren el API
completo contra la base real, incluida la de peticiones simultáneas:

```bash
mvn test -Ddynamodb.endpoint=http://localhost:8000
```

## Estructura

```
backend/
  template.yaml            API Gateway, Lambda y tablas
  samconfig.toml           opciones por defecto de sam local
  src/main/java/pe/innova/examenes/
    http/                  ApiHandler: rutas, JSON y códigos de estado
    servicio/              ExamenService: reglas de negocio
    repositorio/           interfaces y su implementación en DynamoDB
    modelo/                Examen, Agenda, Bloque y catálogos
    config/                variables de entorno y cliente de DynamoDB
  src/test/java/           pruebas unitarias y de integración
frontend/                  index.html, styles.css y app.js
seed/                      init.sh (tablas) y catalogos.json (sedes, grados y cursos)
docker-compose.yml         DynamoDB Local y el seed
```
