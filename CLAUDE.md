# CLAUDE.md — Microservicios de Eventos, Tickets y Resúmenes de Compra con RabbitMQ y DLQ (Exp3)

Instrucciones para trabajar en este repositorio. Responde y documenta siempre en español.

## Contexto

Proyecto estudiantil (CDY2204). En Exp1 se construyó una API de eventos, compras y tickets por entrada
con PDF en EFS y S3. En **Exp2** (rama `Exp2`) se simplifica a un **microservicio con CRUD completo de eventos**:
al crear un evento se genera su ticket PDF y se guarda en un bucket S3; el PDF se puede descargar.

En **Exp3** (feature `specs/002-mq-resumen-compra`, constitución 2.0.0) el sistema pasa a **dos microservicios**
en el mismo repo y la misma EC2, comunicados por **RabbitMQ**: el **productor** (`ms-productor/`, el servicio de
eventos + `POST /api/compras`, que publica la boleta en la cola) y el **consumidor** (`ms-consumidor/`, que extrae
boletas bajo demanda y las guarda en la tabla `resumenes_compra`).

En la feature `specs/003-tickets-cola-dlq` (constitución 3.0.0) **la generación del ticket pasa por la cola**:
POST/PUT de eventos solo publican una `SolicitudTicket` en `tickets-evento` (202) y un `@RabbitListener` del
consumidor guarda el evento, genera el PDF y lo sube a S3. Los errores van a una **DLQ** (`dlx.exchange` →
`tickets-evento.dlq` / `resumenes-compra.dlq`) que alimenta solo RabbitMQ. Ambos servicios comparten la BD `eventos`.

Repositorio: https://github.com/CarlosJRF/Exp1_CDY2204. Las features nuevas se desarrollan, prueban y validan
en **`development`** y luego se fusionan en **`main`**, la rama principal y la única que despliega
(desde 2026-11-30 contiene Exp2). `Exp2` queda como referencia histórica y ya no despliega.

**Constitución SDD**: `.specify/memory/constitution.md` prevalece sobre este archivo; ante un conflicto,
avisar al usuario antes de actuar.

## Alcance

- Productor: CRUD de eventos (POST/PUT publican en la cola) + descarga del ticket PDF + `POST /api/compras`.
  Consumidor: listener automático de `tickets-evento` (sin endpoint), consumir y consultar resúmenes.
  **No agregar otros endpoints** ni funcionalidades (sin persistir compras en el productor, tickets por usuario,
  estadísticas, EFS, login, Swagger, LocalStack/MinIO, reintentos, código que publique o consuma en las DLQ,
  código de simulación de errores ni microservicios extra).
- Seguridad (feature `specs/001-jwt-resource-server`): todas las rutas de ambos servicios exigen un JWT de Azure (Entra ID, tenant Duoc9b,
  OAuth2 *client credentials*). Dos capas: JWT Authorizer del **API Gateway** (HTTP API, stage `DEV`,
  `https://2mbsffui99.execute-api.us-east-1.amazonaws.com/DEV`) y **Spring Security como OAuth2 Resource Server** en
  cada servicio (protege también el acceso directo a la EC2).
- Roles (feature `specs/004-roles-azure`, constitución 3.1.0): 2 *App roles* de Azure (tipo Applications) en la app
  de la API, que llegan en el claim `roles` (Spring: `authorities-claim-name=roles`, `authority-prefix=ROLE_`).
  **Separación estricta**: `Tickets.Descargar` → solo `GET /api/eventos/{id}/ticket`; `Eventos.Gestionar` → todas las
  demás rutas de ambos servicios (no descarga). Token válido sin el rol → **403** (`insufficient_scope`). Dos clientes
  client credentials: el actual (`4136d298…`, gestor) y `eventos-descargador`. El JWT Authorizer del gateway solo
  evalúa scopes: autentica, y los roles los aplica Spring. Paso a paso de Azure: `specs/004-roles-azure/quickstart.md`.
  Si Azure no responde al verificar, Spring responde 500 (decisión del usuario, sin código extra).

## Decisiones tomadas con el usuario

| Tema | Decisión |
|------|----------|
| Cuenta AWS | AWS Academy Learner Lab, región `us-east-1`. Sin access keys en la EC2: el SDK usa el rol **LabInstanceProfile** (cadena de credenciales por defecto). |
| Persistencia | Datos del evento (`nombre`, `fecha`, `precio`) en PostgreSQL; solo el PDF se guarda en S3. Una sola BD `eventos` para ambos servicios (tablas `eventos` y `resumenes_compra`). |
| EFS | Eliminado (código, compose, workflow). El PDF se genera en memoria y se sube directo a S3. |
| Generación del PDF | Por la cola: POST/PUT publican `SolicitudTicket` (CREAR/ACTUALIZAR) → 202; el consumidor guarda/actualiza el evento, genera el PDF y lo sube (sobrescribe) en una transacción. En DELETE el productor lo borra de S3. |
| Clave S3 | `evento{id}/ticket.pdf` (ej. `evento1/ticket.pdf`). |
| Descarga | `GET /api/eventos/{id}/ticket` lee el PDF desde S3 y lo devuelve como `application/pdf` (attachment `evento{id}-ticket.pdf`). |
| Fallo de S3 | DELETE/descarga responden **502** (DELETE revierte la BD). En el consumidor, si BD/PDF/S3 fallan se revierte el evento y el mensaje se rechaza sin requeue → `tickets-evento.dlq`. |
| Bucket | Ya existe; se pasa por el secret `S3_BUCKET`. |
| BD en la EC2 | El workflow ejecuta `docker compose down -v` en **cada** deploy: la BD queda vacía tras desplegar (aceptado; los PDF antiguos quedan en S3). |
| Formato PDF | Apache PDFBox. |
| Git | Desarrollo en `development`; merge a `main` solo tras validar. Claude hace commit y push. |
| Cola | RabbitMQ 4 (`rabbitmq:4-management`). Tickets: `eventos.exchange` / `evento.ticket` / `tickets-evento`. Compras: `compras.exchange` / `compra.resumen` / `resumenes-compra`. Ambas colas con `x-dead-letter-exchange=dlx.exchange` y `x-dead-letter-routing-key=<cola>.dlq`. |
| DLQ | `dlx.exchange` (direct) → `tickets-evento.dlq` y `resumenes-compra.dlq`, durables, sin productor ni consumidor: auditoría por consola/API de gestión (header `x-death`). Errores simulados = mensajes inválidos publicados a mano desde Postman. Sin reintentos. |
| Consumo de tickets | Automático: `@RabbitListener`, `acknowledge-mode=auto`, `default-requeue-rejected=false`, `prefetch=1`; cualquier error → `AmqpRejectAndDontRequeueException`. |
| Demora del listener | Para la demo (como el ejemplo del curso `msrabbitmq`): `TicketListener` espera `app.tickets.demora-ms` (`TICKETS_DEMORA_MS`, default 5000, 0 = sin demora) antes de procesar, fuera de la transacción: en la consola se ve Unacked + Ready acumulado. Sin endpoints de pausar/reanudar. |
| Logs | SLF4J por paso (`[TICKETS]`, `[COMPRAS]`, `[RESUMENES]`), WARN en rechazos. Se silencian el stack trace de `ConditionalRejectingErrorHandler` y los avisos de fuentes de PDFBox. |
| Compra | `POST /api/compras` calcula la boleta (UUID, evento, fecha, cantidad, precio unitario, total, fecha de compra), la publica y responde 202. El productor **no** la guarda. |
| Consumo de boletas | Bajo demanda (`basicGet` con ack manual), una boleta por petición. Ack solo tras guardar; BD caída → nack con requeue (502); mensaje inválido → nack sin requeue → `resumenes-compra.dlq` (502); `codigoBoleta` repetido → ack y 200. |
| Consola RabbitMQ | Puerto 15672 público; usuario `RABBITMQ_USER` (default `eventos`), clave del secret `RABBITMQ_PASSWORD`. 5672 solo interno. |
| Memoria EC2 | t3.large (8 GB) + swap 2 GB; `-Xmx256m -XX:MaxMetaspaceSize=128m` por JVM; RabbitMQ `mem_limit: 256m` (~750 MB medidos en total). |

## Endpoints

Productor (puerto 8080):

| Método | Ruta | Descripción | Respuestas |
|--------|------|-------------|-----------|
| GET | `/api/eventos` | Lista eventos | 200 |
| GET | `/api/eventos/{id}` | Obtiene un evento | 200 / 404 |
| POST | `/api/eventos` | Publica la solicitud CREAR en `tickets-evento` | 202 / 400 / 502 |
| PUT | `/api/eventos/{id}` | Valida que exista y publica la solicitud ACTUALIZAR | 202 / 400 / 404 / 502 |
| DELETE | `/api/eventos/{id}` | Borra el PDF de S3 y el evento | 204 / 404 / 502 |
| GET | `/api/eventos/{id}/ticket` | Descarga el PDF desde S3 (404 si aún no se procesa) | 200 / 404 / 502 |
| POST | `/api/compras` | Calcula la boleta y la publica en la cola | 202 / 400 / 404 / 502 |

Consumidor (puerto 8081):

| Método | Ruta | Descripción | Respuestas |
|--------|------|-------------|-----------|
| POST | `/api/resumenes/consumir` | Extrae una boleta y la guarda en `resumenes_compra` | 201 / 200 (ya registrada) / 204 (cola vacía) / 502 |
| GET | `/api/resumenes` | Lista los resúmenes | 200 |
| GET | `/api/resumenes/{id}` | Obtiene un resumen | 200 / 404 |

Body de POST/PUT de eventos: `{"nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000}`. Respuesta 202:
`{"operacion":"CREAR","eventoId":null,"nombre":...,"fecha":...,"precio":...,"solicitadoEn":...}` (sin id: el cliente
busca el evento por nombre en `GET /api/eventos`).
Body de compra: `{"eventoId":1,"cantidad":2}` (`cantidad` ≥ 1).
Todas las rutas responden además **401** sin token o con un token inválido (`WWW-Authenticate: Bearer`) y **403** con un
token válido sin el rol de la ruta (descarga: `Tickets.Descargar`; el resto: `Eventos.Gestionar`).

## Código del productor (`ms-productor/`, paquete `cl.duoc.eventos`)

- `model/Evento`: entidad JPA (tabla `eventos`) con validaciones (`@NotBlank`, `@NotNull`, `@PositiveOrZero`).
- `repository/EventoRepository`: `JpaRepository<Evento, Long>`.
- `config/S3Config`: bean `S3Client` con la región de `AWS_REGION`, sin llaves en el código.
- `config/SecurityConfig`: `SecurityFilterChain` stateless, sin CSRF; constantes `ROL_GESTOR`/`ROL_DESCARGA`;
  `GET /api/eventos/*/ticket` → `hasRole(ROL_DESCARGA)`, el resto → `hasRole(ROL_GESTOR)`; permite el dispatch
  `ERROR` para conservar los cuerpos 400/404/502. El `JwtDecoder` lo crea el auto-config desde `issuer-uri` + `audiences`.
  Quita el `OAuth2ProtectedResourceMetadataFilter` (Spring Security 7 publicaba sin auth `/.well-known/oauth-protected-resource`).
- Tests (`src/test/java/cl/duoc/eventos/security/`): `@WebMvcTest` (`EventoController` + `CompraController`) con JWKS
  local (`JwtTestSupport`, `tokenConRoles(...)`; `tokenValido()` = gestor) y una clase por historia (`AccesoSinTokenTest`,
  `TokenValidoTest`, `TokenAjenoTest`, `RolesTest`).
  `./mvnw test`, sin Azure, BD, S3 ni RabbitMQ.
- `service/TicketPdfService`: get/delete del PDF en S3 (la generación está en el consumidor). **Única clase del productor que toca S3.**
- `service/EventoService`: listar/buscar; `crear`/`actualizar` publican `dto/SolicitudTicket` con `RabbitTemplate`
  (`AmqpException` → 502); `eliminar` transaccional (S3 + BD). **Única clase que publica solicitudes de ticket.**
- `controller/EventoController`: `/api/eventos`, delega en `EventoService`.
- `config/RabbitMQConfig`: constantes `COLA`, `EXCHANGE`, `ROUTING_KEY`, `COLA_TICKETS`, `EXCHANGE_TICKETS`,
  `ROUTING_KEY_TICKETS`, `DLX`, `DLQ_TICKETS`, `DLQ_RESUMENES`; colas principales con `QueueBuilder...deadLetterExchange`,
  exchanges, DLQ, bindings y `JacksonJsonMessageConverter` (Spring AMQP 4, Jackson 3). La conexión la arma el
  auto-config con `spring.rabbitmq.*`. **Debe ser idéntica a la del consumidor** (si no, PRECONDITION_FAILED).
- `dto/CompraRequest` (record validado), `dto/ResumenCompra` (record = boleta) y `dto/SolicitudTicket` (record).
- `service/CompraService`: busca el evento (404), arma la boleta y la publica; `AmqpException` → 502.
  **Única clase que publica boletas.**
- `controller/CompraController`: `POST /api/compras` → 202.

## Código del consumidor (`ms-consumidor/`, paquete `cl.duoc.resumenes`)

- `ResumenesApplication` (puerto 8081). `config/SecurityConfig` (como el del productor, todo con `ROL_GESTOR`), `config/S3Config` (copia) y
  `config/RabbitMQConfig` (misma topología, sin conversor: el JSON se lee con el `JsonMapper` de Spring Boot hacia
  `dto/BoletaMensaje` y `dto/SolicitudTicket`).
- `model/Evento` (copia exacta de la entidad del productor, tabla `eventos`) + `repository/EventoRepository`.
- `model/ResumenCompra`: entidad (tabla `resumenes_compra`, `codigoBoleta` único, sin FK al evento).
- `repository/ResumenCompraRepository` (`findByCodigoBoleta`).
- `dto/SolicitudTicket`: record + `error()` (revalida: el mensaje puede venir publicado a mano).
- `listener/TicketListener`: `@RabbitListener(tickets-evento)`, espera la demora, lee el `Message` con el `JsonMapper`, valida y delega;
  ante cualquier error loguea `RECHAZADO → DLQ` y lanza `AmqpRejectAndDontRequeueException`.
- `service/TicketService`: `@Transactional procesar()`: guarda/actualiza el evento (`saveAndFlush`), genera el PDF
  (PDFBox) y lo sube a S3; si algo falla, rollback. **Única clase del consumidor que toca S3.**
- `service/ResumenCompraService`: `consumir()` con `rabbitTemplate.execute` + `basicGet(COLA, false)`; `listar`, `buscar`.
  RabbitTemplate envuelve en `AmqpException` lo que se lanza dentro del callback: se desenvuelve el
  `ResponseStatusException`.
- `controller/ResumenCompraController`: `/api/resumenes`.
- Tests (`src/test/java/cl/duoc/resumenes/security/`): mismo patrón `JwtTestSupport` que el productor, con `RolesTest`.
- Estilo: inyección por constructor, `ResponseStatusException` para errores, sin Lombok, comentarios breves en español.

## Configuración (variables de entorno)

| Variable | Uso | Default local |
|----------|-----|---------------|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | PostgreSQL | localhost / postgres |
| `S3_BUCKET` | Bucket de tickets | vacío → POST/PUT/DELETE/descarga responden 502 |
| `AWS_REGION` | Región del cliente S3 | `us-east-1` |
| `JWT_ISSUER_URI` | Emisor esperado del JWT | `https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0` |
| `JWT_AUDIENCE` | Audiencia esperada del JWT | `4136d298-a33e-4e61-b0e7-56bdff1ba567` |
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | Broker (ambos servicios) | `localhost` / `5672` (compose: `rabbitmq`) |
| `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | Credenciales del broker | `guest` fuera de compose; `eventos`/`eventos` en compose |
| `TICKETS_DEMORA_MS` | Demora del listener de tickets antes de procesar (solo consumidor) | `5000` |

Ambos servicios usan `DB_URL` con default `jdbc:postgresql://localhost:5432/eventos` y `S3_BUCKET`/`AWS_REGION`
(productor: descarga/borrado; consumidor: subida). En local, compose pasa también `AWS_*` opcionales a ambos.

El servicio no usa el client secret de Azure. Postman toma `clientSecret` (gestor) y `clientIdDescargador` /
`clientSecretDescargador` (descargador) de `postman_env_Exp2.local.json` (ignorado por git). El pre-request de las
colecciones pide los dos tokens (`accessToken`, `accessTokenDescargador`); las descargas usan el del descargador.

En la EC2 nunca se configuran access keys: las credenciales vienen del rol de la instancia (IMDS).
Para que el contenedor alcance el IMDS, la instancia debe tener *Metadata response hop limit* = 2.

## Despliegue (`.github/workflows/deploy.yml`)

- Se dispara con push a **`main`**.
- Job `build-push` (matrix): construye y publica `<usuario>/ms-productor:latest` y `<usuario>/ms-consumidor:latest`.
- Job `deploy`: falla si falta `RABBITMQ_PASSWORD`; copia `docker-compose.yml` a `~/eventos` (`initdb/` ya no existe); asegura un swap
  de 2 GB (recrea un `/swapfile` menor), instala Docker y compose si faltan
  (Ubuntu `apt-get` / Amazon Linux 2023 `dnf`), escribe `~/eventos/.env` (permisos 600) con las variables para compose,
  `down -v --remove-orphans` (reinicia BD, colas y DLQ; quita el contenedor `app` de Exp2), `docker system prune -af` (libera disco antes de descargar), `docker compose pull` y `up -d`.
  No usar `sudo -E`: el `sudo-rs` de Ubuntu 26.04 lo ignora y las variables no llegan a compose.
- EC2 actual (desde 2026-12-07): **t3.large** (8 GB RAM), Ubuntu 26.04 (usuario `ubuntu`), disco 20 GiB gp3, rol
  `LabInstanceProfile`, hop limit 2, misma IP elástica (secret `EC2_HOST`). La anterior (6,7 GB de disco) se quedaba sin
  espacio al descargar las 4 imágenes.
- Secrets: `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `EC2_HOST`, `EC2_USER`, `EC2_SSH_KEY`, `DB_PASSWORD`, `S3_BUCKET`,
  `RABBITMQ_PASSWORD`. (`EFS_ID` ya no se usa.)
- GitHub Variables opcionales: `JWT_ISSUER_URI`, `JWT_AUDIENCE`, `RABBITMQ_USER` (no son secretos; vacías → default de compose).
- Manual en AWS: Security Group con 8081 y 15672; rutas del API Gateway `POST /api/compras` (→ 8080),
  `POST /api/resumenes/consumir`, `GET /api/resumenes`, `GET /api/resumenes/{id}` (→ 8081), con el JWT Authorizer
  e integraciones `http://` (con `https://` el gateway responde 503).

## Comandos útiles

```bash
(cd ms-productor && ./mvnw test)       # tests del productor
(cd ms-consumidor && ./mvnw test)      # tests del consumidor
docker compose up -d --build           # levantar productor, consumidor, PostgreSQL y RabbitMQ en local
docker compose logs -f productor consumidor   # seguir cada paso ([TICKETS], [COMPRAS], [RESUMENES])
aws s3 ls s3://$S3_BUCKET --recursive  # (en la EC2 o CloudShell) ver PDF en S3
```

## Documentación

- `README.md`, `postman_collection.json` (requests sueltos; `baseUrl` 8080 y `baseUrlConsumidor` 8081) y
  `postman_collection_Exp2.json` (ciclo completo encadenado con validación del PDF y del flujo compra → cola → consumo;
  `baseUrl` y `baseUrlConsumidor` = API Gateway, stage `DEV`) se actualizan con cada cambio de endpoints.
  POST/PUT de eventos esperan 202 y pasos de espera buscan el evento por nombre (reintento acotado). Los pasos
  `06r1`–`06r5` de la colección Exp2 prueban los 403 por rol.
  `postman_collection_RabbitMQ.json` prueba las colas con la API de gestión de RabbitMQ (topología con DLX/DLQ,
  mensajes manuales, monitoreo, la carpeta **6 Acumulación en la cola** (Ready/Unacked con la demora del listener) y la
  carpeta **7 Simulación de errores → DLQ** con 5 solicitudes inválidas y la auditoría de `tickets-evento.dlq`); `rabbitPassword` solo en el environment local.
- `Guia_Exp3_CDY2204.odt`: material de estudio personal (ignorado por git, `*.odt`). Explica el sistema de dos
  microservicios, los conceptos (mensajería, AMQP, ack/nack, BD por servicio, seguridad), la preparación en AWS/GitHub,
  los problemas de despliegue resueltos, el monitoreo desde la consola de RabbitMQ (crear exchange/cola/binding a mano,
  publicar mensajes, simular fallas) y un checklist de pruebas. Se mantiene sincronizada con el sistema.
  `Guia_Exp2_CDY2204.odt` y `Guia_Exp1_CDY2204.odt` quedan como referencia.
- `PLAN_Exp2.md`: plan de trabajo de la refactorización (ignorado por git).
