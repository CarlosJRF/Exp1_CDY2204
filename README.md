# Eventos, tickets y resúmenes de compra con RabbitMQ y DLQ (Exp3)

Dos microservicios (Java 21 + Spring Boot 4) que se comunican solo por colas **RabbitMQ**, desplegados en la misma EC2:

| Microservicio | Carpeta | Puerto | Responsabilidad |
|---------------|---------|--------|-----------------|
| **Productor** | `ms-productor/` | 8080 | API de eventos: crear y actualizar **publican una solicitud de ticket** en la cola (202); consulta, borrado y descarga del PDF desde S3. Crea el **resumen de compra** (boleta) y lo publica en la cola |
| **Consumidor** | `ms-consumidor/` | 8081 | Procesa **automáticamente** las solicitudes de ticket (guarda el evento, genera el PDF y lo sube a S3) y extrae boletas bajo demanda hacia `resumenes_compra` |

```
cliente ─POST/PUT /api/eventos─▶ ms-productor ─solicitud─▶ eventos.exchange ─▶ tickets-evento ─@RabbitListener─▶ ms-consumidor
                                                                                   │ (rechazo)                    ├─▶ PostgreSQL (eventos)
                                                                                   ▼                              └─▶ S3 evento{id}/ticket.pdf
                                                                 dlx.exchange ─▶ tickets-evento.dlq   (auditoría)

cliente ─POST /api/compras─▶ ms-productor ─boleta─▶ compras.exchange ─▶ resumenes-compra ◀─basicGet─ ms-consumidor ─▶ resumenes_compra
                                                                              │ (boleta inválida)
                                                                              ▼
                                                            dlx.exchange ─▶ resumenes-compra.dlq   (auditoría)
```

Infraestructura en `docker-compose.yml`: `db` (PostgreSQL 16, **una sola BD `eventos`** compartida con las tablas
`eventos` y `resumenes_compra`), `rabbitmq` (`rabbitmq:4-management`, consola en el puerto **15672**), `productor` y
`consumidor`.

## Endpoints del productor (puerto 8080)

| Método | Ruta                       | Descripción                                   | Respuestas            |
|--------|----------------------------|-----------------------------------------------|-----------------------|
| GET    | /api/eventos               | Lista los eventos                             | 200                   |
| GET    | /api/eventos/{id}          | Obtiene un evento                             | 200 / 404             |
| POST   | /api/eventos               | Publica la solicitud de creación (ticket por cola) | 202 / 400 / 502  |
| PUT    | /api/eventos/{id}          | Publica la solicitud de actualización         | 202 / 400 / 404 / 502 |
| DELETE | /api/eventos/{id}          | Elimina el PDF de S3 y el evento              | 204 / 404 / 502       |
| GET    | /api/eventos/{id}/ticket   | Descarga el ticket PDF desde S3               | 200 / 404 / 502       |

Ejemplo de evento: `{"nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000}`

POST y PUT **no** escriben en la BD ni en S3: validan el body (400), en el PUT comprueban que el evento exista (404) y
publican una `SolicitudTicket` en la cola `tickets-evento`. Responden **202** con la solicitud (502 si RabbitMQ no la acepta):

```json
{"operacion":"CREAR","eventoId":null,"nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000,
 "solicitadoEn":"2026-12-13T10:15:30"}
```

El consumidor la procesa en segundos: el evento aparece en `GET /api/eventos` (se busca por nombre, porque el id lo
asigna el consumidor) y el ticket se puede descargar. Hasta entonces la descarga responde 404.
DELETE y la descarga siguen siendo síncronos: si S3 falla (o `S3_BUCKET` no está configurado) responden **502** y el
DELETE no borra el evento de la BD.

| Método | Ruta | Descripción | Respuestas |
|--------|------|-------------|-----------|
| POST | /api/compras | Calcula la boleta y la publica en la cola (no la guarda) | 202 / 400 / 404 / 502 |

Body: `{"eventoId":1,"cantidad":2}` (`cantidad` ≥ 1). Respuesta 202 (la boleta que viaja por la cola):

```json
{"codigoBoleta":"d5460fdb-...","eventoId":1,"evento":"Concierto Rock","fechaEvento":"2026-12-15",
 "cantidad":2,"precioUnitario":25000.00,"precioTotal":50000.00,"fechaCompra":"2026-12-07T21:59:11.77"}
```

404 si el evento no existe; 502 si RabbitMQ no acepta el mensaje.

## Endpoints del consumidor (puerto 8081)

| Método | Ruta | Descripción | Respuestas |
|--------|------|-------------|-----------|
| POST | /api/resumenes/consumir | Extrae **una** boleta de la cola y la guarda en `resumenes_compra` | 201 / 200 / 204 / 502 |
| GET | /api/resumenes | Lista los resúmenes registrados | 200 |
| GET | /api/resumenes/{id} | Obtiene un resumen | 200 / 404 |

- **201**: boleta registrada (incluye `id` y `fechaRegistro`). **204**: la cola está vacía.
- **200**: la boleta ya estaba registrada (reentrega); se retira de la cola sin duplicarla (`codigoBoleta` único).
- **502**: RabbitMQ o la BD no disponibles. La boleta se confirma (*ack*) solo después de guardarla: si el guardado
  falla vuelve a la cola. Un mensaje que no es una boleta válida se rechaza sin reencolar y va a `resumenes-compra.dlq`.

## Procesamiento de tickets (consumidor)

`TicketListener` (`@RabbitListener` sobre `tickets-evento`) recibe cada solicitud apenas llega y `TicketService` la
procesa en **una transacción**: CREAR guarda el evento (ACTUALIZAR lo busca y lo modifica), genera el PDF con PDFBox y
lo sube a S3 (`evento{id}/ticket.pdf`). Si todo sale bien el mensaje se confirma (*ack*).

Para la demo, el listener **espera 5 s antes de procesar** cada solicitud (`TICKETS_DEMORA_MS`, 0 la desactiva) y
toma una a la vez (`prefetch=1`): en la consola (*Queues > tickets-evento*) se ve 1 mensaje **Unacked** y los demás
acumulados en **Ready**, que van bajando cada ~5 s. La carpeta *6 Acumulación en la cola* de la colección de RabbitMQ
lo demuestra con 3 solicitudes seguidas.

Si algo falla (JSON malformado, faltan datos, precio negativo, evento inexistente, error del PDF, S3 caído o
`S3_BUCKET` vacío) la BD se revierte y el mensaje se **rechaza sin reencolar**: RabbitMQ lo deriva a
`tickets-evento.dlq`. No hay reintentos.

## RabbitMQ y DLQ

| Exchange | Cola | Routing key | Rechazos van a |
|----------|------|-------------|----------------|
| `eventos.exchange` | `tickets-evento` | `evento.ticket` | `tickets-evento.dlq` |
| `compras.exchange` | `resumenes-compra` | `compra.resumen` | `resumenes-compra.dlq` |
| `dlx.exchange` | `tickets-evento.dlq`, `resumenes-compra.dlq` | nombre de la DLQ | — |

- Las colas principales se declaran con `x-dead-letter-exchange=dlx.exchange` y `x-dead-letter-routing-key=<cola>.dlq`.
  Ambos servicios declaran la misma topología al conectarse (da igual cuál arranque primero).
- Las **DLQ no tienen productor ni consumidor**: las alimenta RabbitMQ y sirven de registro para auditar los fallos.
  Cada mensaje conserva su contenido original y el header `x-death` (motivo `rejected`, cola de origen, fecha y
  cantidad de rechazos). Se revisan en la consola (*Queues > tickets-evento.dlq > Get messages*) o con la colección
  de Postman de RabbitMQ.
- Si en local la cola `resumenes-compra` ya existía sin DLX (versión anterior), ejecutar `docker compose down` una vez:
  RabbitMQ no permite redeclarar una cola con otros argumentos.
- Consola web: `http://<host>:15672`, usuario `RABBITMQ_USER` (por defecto `eventos`) y clave `RABBITMQ_PASSWORD`.
  El usuario `guest` no se usa (solo funciona desde localhost). El puerto 5672 no se publica: solo lo usan los
  contenedores en la red interna de compose.

## Seguridad

Todas las rutas de **ambos** microservicios exigen `Authorization: Bearer <token>` con un JWT emitido por Azure (Entra ID, tenant Duoc9b).
La validación ocurre en dos capas:

1. **API Gateway** (HTTP API, stage `DEV`): JWT Authorizer en todas las rutas.
2. **Cada microservicio**: Spring Security como OAuth2 Resource Server (`config/SecurityConfig`) valida firma (JWKS
   obtenido por discovery del emisor), emisor, audiencia y vigencia. Protege también el acceso directo a la EC2.

| Caso | Respuesta |
|------|-----------|
| Sin token, token mal formado, expirado, de otro emisor u otra audiencia | **401** con `WWW-Authenticate: Bearer` |
| Azure no disponible para verificar el token | **500** (el token nunca se acepta) |
| Token válido **sin el rol** de la ruta | **403** con `WWW-Authenticate: Bearer error="insufficient_scope"` |
| Token válido con el rol | la respuesta normal del endpoint |

### Roles (Azure App roles)

Dos *App roles* (tipo *Applications*) definidos en la app de la API llegan en el claim `roles` del token; Spring los
usa como `ROLE_<valor>` (`authorities-claim-name=roles`, `authority-prefix=ROLE_`). **Separación estricta**:

| Rol | Rutas permitidas | Cliente de Azure |
|-----|------------------|------------------|
| `Tickets.Descargar` | solo `GET /api/eventos/{id}/ticket` | `eventos-descargador` |
| `Eventos.Gestionar` | todas las demás rutas del productor y del consumidor (no descarga) | el cliente actual (`4136d298…`) |

El JWT Authorizer del API Gateway solo evalúa *scopes*, así que autentica (firma, emisor, audiencia) y es Spring
Security quien aplica los roles en cada servicio. Configuración paso a paso en Azure:
[`specs/004-roles-azure/quickstart.md`](specs/004-roles-azure/quickstart.md).

El token se obtiene con OAuth 2.0 *Client Credentials*
(`POST https://login.microsoftonline.com/common/oauth2/v2.0/token`, `grant_type=client_credentials`,
`client_id`, `client_secret`, `scope=https://Duoc9b.onmicrosoft.com/<clientId>/.default`).
El servicio **no** necesita el client secret: solo conoce el emisor y la audiencia.

| Variable | Default |
|----------|---------|
| `JWT_ISSUER_URI` | `https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0` |
| `JWT_AUDIENCE` | `4136d298-a33e-4e61-b0e7-56bdff1ba567` |

Pruebas automatizadas de seguridad (no requieren Azure, BD, S3 ni RabbitMQ):

```bash
(cd ms-productor && ./mvnw test)
(cd ms-consumidor && ./mvnw test)
```

## Ejecutar localmente

```bash
export S3_BUCKET=<tu-bucket>
export AWS_ACCESS_KEY_ID=... AWS_SECRET_ACCESS_KEY=... AWS_SESSION_TOKEN=...   # credenciales del Learner Lab
export RABBITMQ_PASSWORD=clave-local
docker compose up -d --build
```

Productor en `http://localhost:8080`, consumidor en `http://localhost:8081`, consola RabbitMQ en `http://localhost:15672`.
Ver las tablas: `docker compose exec db psql -U postgres -d eventos -c 'select * from eventos' -c 'select * from resumenes_compra'`.

### Logs de cada paso

Ambos servicios escriben una línea por paso del flujo (prefijos `[TICKETS]`, `[COMPRAS]`, `[RESUMENES]`).
En la EC2: `cd ~/eventos && sudo docker compose logs -f productor consumidor`.

```
productor  | [TICKETS] Solicitud CREAR publicada en tickets-evento: eventoId=null, nombre=Concierto Rock
consumidor | [TICKETS] Solicitud recibida de tickets-evento: {"operacion":"CREAR",...}
consumidor | [TICKETS] Procesando en 5.0 s (mensaje Unacked en la consola)
consumidor | [TICKETS] Evento guardado en BD id=1 (se confirma al terminar)
consumidor | [TICKETS] PDF generado (964 bytes)
consumidor | [TICKETS] PDF subido a S3 bucket=... clave=evento1/ticket.pdf
consumidor | [TICKETS] OK: CREAR del evento id=1 completada (ack)
consumidor | [TICKETS] RECHAZADO → DLQ tickets-evento.dlq: solicitud inválida: precio negativo: -5
```

| Variable | Uso | Default local |
|----------|-----|---------------|
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | Broker (compose usa `rabbitmq:5672`) | `localhost` / `5672` |
| `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | Credenciales del broker | `eventos` / `eventos` en compose |
| `S3_BUCKET`, `AWS_REGION` | Bucket y región de S3 (productor: descarga/borrado; consumidor: subida) | vacío / `us-east-1` |
| `TICKETS_DEMORA_MS` | Demora del listener antes de procesar cada solicitud (demo de Ready/Unacked) | `5000` |

## Pruebas con Postman

- `postman_collection.json`: requests sueltos del CRUD, compras/resúmenes y casos de error (`baseUrl` = `http://localhost:8080`,
  `baseUrlConsumidor` = `http://localhost:8081`).
  Usa la misma autenticación que la colección Exp2: `postman collection run postman_collection.json -e postman_env_Exp2.local.json`.
- `postman_collection_Exp2.json`: ciclo completo encadenado a través del API Gateway (`baseUrl` = `https://2mbsffui99.execute-api.us-east-1.amazonaws.com/DEV`, stage `DEV`, que reenvía a la EC2 `http://100.61.249.100:8080`).
  POST sin token (401) → GET sin token (401) → crear (202) → esperar a que el consumidor lo registre (busca por nombre) →
  listar → obtener → descargar PDF → actualizar (202) → esperar la actualización → descargar PDF actualizado →
  vaciar cola → comprar sin token (401) → comprar (202) → cantidad 0 (400) → evento inexistente (404) → consumir sin token (401) →
  consumir (201, misma boleta) → cola vacía (204) → listar/obtener resúmenes → resumen inexistente (404) → eliminar → 404.
  `baseUrlConsumidor` apunta también al API Gateway (rutas `/api/resumenes*` hacia el puerto 8081 de la EC2).
  Valida el PDF (`Content-Type`, `Content-Disposition`, firma `%PDF`, que cambie tras el PUT).
  - **Autenticación**: todas las rutas exigen el JWT de Azure (ver *Seguridad*).
    La colección usa OAuth 2.0 *Client Credentials* (variables `tokenUrl`, `clientId`, `scope`); un pre-request
    obtiene **dos tokens** y los reutiliza hasta que expiran: `accessToken` (cliente gestor) para casi todo y
    `accessTokenDescargador` (cliente descargador) para las descargas del ticket (04, 06, 09).
  - **Roles**: los pasos `06r1`–`06r5` comprueban los 403 (el descargador no lista, crea, compra ni consume; el
    gestor no descarga).
  - Los **secretos no se versionan**: van en `postman_env_Exp2.local.json` (ignorado por git), con las variables
    `clientSecret`, `clientIdDescargador` y `clientSecretDescargador`. Importarlo en Postman y seleccionarlo como environment.
  Ejecutar con *Run collection* o `postman collection run postman_collection_Exp2.json -e postman_env_Exp2.local.json`.
- `postman_collection_RabbitMQ.json`: pruebas de RabbitMQ. Usa la API de gestión de la consola
  (`rabbitApi` = `http://100.61.249.100:15672/api`, Basic Auth `rabbitUser`/`rabbitPassword`) para crear y verificar
  exchanges, colas, bindings, el `dlx.exchange` y las DLQ, mirar mensajes sin consumirlos y publicar boletas a mano
  (válida, repetida, inválida → `resumenes-compra.dlq`, routing key equivocada), y el API Gateway para crear eventos,
  comprar y consumir. La carpeta **6 Acumulación en la cola** publica 3 solicitudes seguidas y muestra Ready/Unacked
  hasta que la cola se vacía; la carpeta **7 Simulación de errores → DLQ** publica 5 solicitudes de ticket inválidas (texto que
  no es JSON, sin nombre, precio negativo, actualizar un evento inexistente, nombre con emoji que hace fallar el PDF),
  audita `tickets-evento.dlq` (header `x-death`) y comprueba que ningún evento fallido quedó en la BD.
  `rabbitPassword` (valor del secret `RABBITMQ_PASSWORD`) va en `postman_env_Exp2.local.json`, nunca en la colección.

## Despliegue

Cada push a la rama **`main`** ejecuta `.github/workflows/deploy.yml`, que:
1. Construye las dos imágenes y las publica en Docker Hub (`<usuario>/ms-productor:latest`, `<usuario>/ms-consumidor:latest`).
2. Se conecta por SSH a la EC2, asegura un swap de 2 GB, instala Docker si falta y levanta PostgreSQL, RabbitMQ y los dos
   microservicios con `docker compose`. Cada JVM corre con `-Xmx256m` y RabbitMQ con un límite de 256 MB.
   En cada despliegue se ejecuta `docker compose down -v`, por lo que **la base de datos y la cola se reinician**.

La EC2 debe tener el rol `LabInstanceProfile` (acceso a S3 sin llaves) y *Metadata response hop limit* = 2.

Secrets requeridos en el repositorio: `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `EC2_HOST`, `EC2_USER`,
`EC2_SSH_KEY`, `DB_PASSWORD`, `S3_BUCKET`, `RABBITMQ_PASSWORD` (sin él el despliegue se detiene: la consola es pública).

GitHub Variables opcionales (no son secretos): `JWT_ISSUER_URI`, `JWT_AUDIENCE`, `RABBITMQ_USER`. Si no existen se usan los defaults.

Configuración manual en AWS:
- **Security Group** de la EC2: abrir los puertos **8081** (consumidor) y **15672** (consola RabbitMQ).
- **API Gateway** (stage `DEV`), con el mismo JWT Authorizer e integraciones **`http://`** (los servicios no usan TLS;
  con `https://` el gateway responde 503):
  `POST /api/compras` → `http://<EIP>:8080/api/compras`, `POST /api/resumenes/consumir`, `GET /api/resumenes` y
  `GET /api/resumenes/{id}` → `http://<EIP>:8081/<misma ruta>`.
