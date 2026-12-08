# CLAUDE.md — Microservicios de Eventos y Resúmenes de Compra con RabbitMQ (Exp3)

Instrucciones para trabajar en este repositorio. Responde y documenta siempre en español.

## Contexto

Proyecto estudiantil (CDY2204). En Exp1 se construyó una API de eventos, compras y tickets por entrada
con PDF en EFS y S3. En **Exp2** (rama `Exp2`) se simplifica a un **microservicio con CRUD completo de eventos**:
al crear un evento se genera su ticket PDF y se guarda en un bucket S3; el PDF se puede descargar.

En **Exp3** (feature `specs/002-mq-resumen-compra`, constitución 2.0.0) el sistema pasa a **dos microservicios**
en el mismo repo y la misma EC2, comunicados por **RabbitMQ**: el **productor** (`ms-productor/`, el servicio de
eventos + `POST /api/compras`, que publica la boleta en la cola) y el **consumidor** (`ms-consumidor/`, que extrae
boletas bajo demanda y las guarda en la tabla `resumenes_compra` de la BD `compras`).

Repositorio: https://github.com/CarlosJRF/Exp1_CDY2204. Las features nuevas se desarrollan, prueban y validan
en **`development`** y luego se fusionan en **`main`**, la rama principal y la única que despliega
(desde 2026-11-30 contiene Exp2). `Exp2` queda como referencia histórica y ya no despliega.

**Constitución SDD**: `.specify/memory/constitution.md` prevalece sobre este archivo; ante un conflicto,
avisar al usuario antes de actuar.

## Alcance

- Productor: CRUD de eventos + descarga del ticket PDF + `POST /api/compras`. Consumidor: consumir y consultar
  resúmenes. **No agregar otros endpoints** ni funcionalidades (sin persistir compras en el productor, tickets por
  usuario, estadísticas, EFS, login, Swagger, LocalStack/MinIO, listeners automáticos ni microservicios extra).
- Seguridad (feature `specs/001-jwt-resource-server`): todas las rutas de ambos servicios exigen un JWT de Azure (Entra ID, tenant Duoc9b,
  OAuth2 *client credentials*). Dos capas: JWT Authorizer del **API Gateway** (HTTP API, stage `DEV`,
  `https://2mbsffui99.execute-api.us-east-1.amazonaws.com/DEV`) y **Spring Security como OAuth2 Resource Server** en
  cada servicio (protege también el acceso directo a la EC2). Sin autorización por roles/scopes (el token no los trae).
  Si Azure no responde al verificar, Spring responde 500 (decisión del usuario, sin código extra).

## Decisiones tomadas con el usuario

| Tema | Decisión |
|------|----------|
| Cuenta AWS | AWS Academy Learner Lab, región `us-east-1`. Sin access keys en la EC2: el SDK usa el rol **LabInstanceProfile** (cadena de credenciales por defecto). |
| Persistencia | Datos del evento (`nombre`, `fecha`, `precio`) en PostgreSQL; solo el PDF se guarda en S3. |
| EFS | Eliminado (código, compose, workflow). El PDF se genera en memoria y se sube directo a S3. |
| Generación del PDF | Al crear (POST). En PUT se regenera y sobrescribe. En DELETE se borra de S3. |
| Clave S3 | `evento{id}/ticket.pdf` (ej. `evento1/ticket.pdf`). |
| Descarga | `GET /api/eventos/{id}/ticket` lee el PDF desde S3 y lo devuelve como `application/pdf` (attachment `evento{id}-ticket.pdf`). |
| Fallo de S3 | POST/PUT/DELETE responden **502** y la operación en BD se revierte (`@Transactional`): BD y S3 siempre consistentes. |
| Bucket | Ya existe; se pasa por el secret `S3_BUCKET`. |
| BD en la EC2 | El workflow ejecuta `docker compose down -v` en **cada** deploy: la BD queda vacía tras desplegar (aceptado; los PDF antiguos quedan en S3). |
| Formato PDF | Apache PDFBox. |
| Git | Desarrollo en `development`; merge a `main` solo tras validar. Claude hace commit y push. |
| Cola | RabbitMQ 4 (`rabbitmq:4-management`): exchange directo `compras.exchange`, routing key `compra.resumen`, cola durable `resumenes-compra`. |
| Compra | `POST /api/compras` calcula la boleta (UUID, evento, fecha, cantidad, precio unitario, total, fecha de compra), la publica y responde 202. El productor **no** la guarda. |
| Consumo | Bajo demanda (`basicGet` con ack manual), una boleta por petición. Ack solo tras guardar; BD caída → nack con requeue (502); mensaje inválido → nack sin requeue (502); `codigoBoleta` repetido → ack y 200. |
| BD del consumidor | BD `compras` en el mismo contenedor PostgreSQL, creada por `initdb/01-compras.sql`. |
| Consola RabbitMQ | Puerto 15672 público; usuario `RABBITMQ_USER` (default `eventos`), clave del secret `RABBITMQ_PASSWORD`. 5672 solo interno. |
| Memoria EC2 | t3.large (8 GB) + swap 2 GB; `-Xmx256m -XX:MaxMetaspaceSize=128m` por JVM; RabbitMQ `mem_limit: 256m` (~750 MB medidos en total). |

## Endpoints

Productor (puerto 8080):

| Método | Ruta | Descripción | Respuestas |
|--------|------|-------------|-----------|
| GET | `/api/eventos` | Lista eventos | 200 |
| GET | `/api/eventos/{id}` | Obtiene un evento | 200 / 404 |
| POST | `/api/eventos` | Crea el evento, genera el PDF y lo sube a S3 | 201 / 400 / 502 |
| PUT | `/api/eventos/{id}` | Actualiza el evento y regenera el PDF en S3 | 200 / 400 / 404 / 502 |
| DELETE | `/api/eventos/{id}` | Borra el PDF de S3 y el evento | 204 / 404 / 502 |
| GET | `/api/eventos/{id}/ticket` | Descarga el PDF desde S3 | 200 / 404 / 502 |
| POST | `/api/compras` | Calcula la boleta y la publica en la cola | 202 / 400 / 404 / 502 |

Consumidor (puerto 8081):

| Método | Ruta | Descripción | Respuestas |
|--------|------|-------------|-----------|
| POST | `/api/resumenes/consumir` | Extrae una boleta y la guarda en `resumenes_compra` | 201 / 200 (ya registrada) / 204 (cola vacía) / 502 |
| GET | `/api/resumenes` | Lista los resúmenes | 200 |
| GET | `/api/resumenes/{id}` | Obtiene un resumen | 200 / 404 |

Body de POST/PUT de eventos: `{"nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000}`.
Body de compra: `{"eventoId":1,"cantidad":2}` (`cantidad` ≥ 1).
Todas las rutas responden además **401** sin token o con un token inválido (`WWW-Authenticate: Bearer`).

## Código del productor (`ms-productor/`, paquete `cl.duoc.eventos`)

- `model/Evento`: entidad JPA (tabla `eventos`) con validaciones (`@NotBlank`, `@NotNull`, `@PositiveOrZero`).
- `repository/EventoRepository`: `JpaRepository<Evento, Long>`.
- `config/S3Config`: bean `S3Client` con la región de `AWS_REGION`, sin llaves en el código.
- `config/SecurityConfig`: `SecurityFilterChain` stateless, sin CSRF, toda ruta autenticada con JWT; permite el dispatch
  `ERROR` para conservar los cuerpos 400/404/502. El `JwtDecoder` lo crea el auto-config desde `issuer-uri` + `audiences`.
  Quita el `OAuth2ProtectedResourceMetadataFilter` (Spring Security 7 publicaba sin auth `/.well-known/oauth-protected-resource`).
- Tests (`src/test/java/cl/duoc/eventos/security/`): `@WebMvcTest` (`EventoController` + `CompraController`) con JWKS
  local (`JwtTestSupport`) y una clase por historia (`AccesoSinTokenTest`, `TokenValidoTest`, `TokenAjenoTest`).
  `./mvnw test`, sin Azure, BD, S3 ni RabbitMQ.
- `service/TicketPdfService`: genera el PDF en memoria y hace put/get/delete en S3. **Única clase que toca S3.**
- `service/EventoService`: CRUD transaccional; coordina BD + `TicketPdfService`.
- `controller/EventoController`: `/api/eventos`, delega en `EventoService`.
- `config/RabbitMQConfig`: constantes `COLA`, `EXCHANGE`, `ROUTING_KEY`; beans Queue/DirectExchange/Binding y
  `JacksonJsonMessageConverter` (Spring AMQP 4, Jackson 3). La conexión la arma el auto-config con `spring.rabbitmq.*`.
- `dto/CompraRequest` (record validado) y `dto/ResumenCompra` (record = boleta).
- `service/CompraService`: busca el evento (404), arma la boleta y la publica; `AmqpException` → 502.
  **Única clase del productor que toca RabbitMQ.**
- `controller/CompraController`: `POST /api/compras` → 202.

## Código del consumidor (`ms-consumidor/`, paquete `cl.duoc.resumenes`)

- `ResumenesApplication` (puerto 8081). `config/SecurityConfig` (copia del productor) y `config/RabbitMQConfig`
  (misma topología, sin conversor: el JSON se lee con el `JsonMapper` de Spring Boot hacia `dto/BoletaMensaje`).
- `model/ResumenCompra`: entidad (tabla `resumenes_compra`, `codigoBoleta` único, sin FK al evento: otra BD).
- `repository/ResumenCompraRepository` (`findByCodigoBoleta`).
- `service/ResumenCompraService`: `consumir()` con `rabbitTemplate.execute` + `basicGet(COLA, false)`; `listar`, `buscar`.
  RabbitTemplate envuelve en `AmqpException` lo que se lanza dentro del callback: se desenvuelve el
  `ResponseStatusException`. **Única clase del consumidor que toca RabbitMQ.**
- `controller/ResumenCompraController`: `/api/resumenes`.
- Tests (`src/test/java/cl/duoc/resumenes/security/`): mismo patrón `JwtTestSupport` que el productor.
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

El consumidor usa `DB_URL` con default `jdbc:postgresql://localhost:5432/compras`; `S3_BUCKET`/`AWS_REGION` solo los usa el productor.

El servicio no usa el client secret de Azure. Postman lo toma de `postman_env_Exp2.local.json` (ignorado por git).

En la EC2 nunca se configuran access keys: las credenciales vienen del rol de la instancia (IMDS).
Para que el contenedor alcance el IMDS, la instancia debe tener *Metadata response hop limit* = 2.

## Despliegue (`.github/workflows/deploy.yml`)

- Se dispara con push a **`main`**.
- Job `build-push` (matrix): construye y publica `<usuario>/ms-productor:latest` y `<usuario>/ms-consumidor:latest`.
- Job `deploy`: falla si falta `RABBITMQ_PASSWORD`; copia `docker-compose.yml` e `initdb/` a `~/eventos`; asegura un swap
  de 2 GB (recrea un `/swapfile` menor), instala Docker y compose si faltan
  (Ubuntu `apt-get` / Amazon Linux 2023 `dnf`), escribe `~/eventos/.env` (permisos 600) con las variables para compose,
  `down -v --remove-orphans` (reinicia BD y cola; quita el contenedor `app` de Exp2), `docker system prune -af` (libera disco antes de descargar), `docker compose pull` y `up -d`.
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
aws s3 ls s3://$S3_BUCKET --recursive  # (en la EC2 o CloudShell) ver PDF en S3
```

## Documentación

- `README.md`, `postman_collection.json` (requests sueltos; `baseUrl` 8080 y `baseUrlConsumidor` 8081) y
  `postman_collection_Exp2.json` (ciclo completo encadenado con validación del PDF y del flujo compra → cola → consumo;
  `baseUrl` y `baseUrlConsumidor` = API Gateway, stage `DEV`) se actualizan con cada cambio de endpoints.
  `postman_collection_RabbitMQ.json` prueba la cola con la API de gestión de RabbitMQ (topología, mensajes manuales,
  monitoreo); `rabbitPassword` solo en el environment local.
- `Guia_Exp3_CDY2204.odt`: material de estudio personal (ignorado por git, `*.odt`). Explica el sistema de dos
  microservicios, los conceptos (mensajería, AMQP, ack/nack, BD por servicio, seguridad), la preparación en AWS/GitHub,
  los problemas de despliegue resueltos, el monitoreo desde la consola de RabbitMQ (crear exchange/cola/binding a mano,
  publicar mensajes, simular fallas) y un checklist de pruebas. Se mantiene sincronizada con el sistema.
  `Guia_Exp2_CDY2204.odt` y `Guia_Exp1_CDY2204.odt` quedan como referencia.
- `PLAN_Exp2.md`: plan de trabajo de la refactorización (ignorado por git).
