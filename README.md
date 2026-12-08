# Eventos y resúmenes de compra con RabbitMQ (Exp3)

Dos microservicios (Java 21 + Spring Boot 4) que se comunican por una cola **RabbitMQ**, desplegados en la misma EC2:

| Microservicio | Carpeta | Puerto | Responsabilidad |
|---------------|---------|--------|-----------------|
| **Productor** | `ms-productor/` | 8080 | CRUD de eventos con **ticket PDF en S3** (`evento{id}/ticket.pdf`) y creación del **resumen de compra** (boleta), que se publica en la cola |
| **Consumidor** | `ms-consumidor/` | 8081 | Extrae boletas de la cola bajo demanda y las guarda en la tabla `resumenes_compra` (BD `compras`) |

```
cliente ─POST /api/compras─▶ ms-productor ─boleta JSON─▶ RabbitMQ (cola resumenes-compra)
cliente ─POST /api/resumenes/consumir─▶ ms-consumidor ◀─basicGet─┘  └─▶ PostgreSQL (BD compras)
```

Infraestructura en `docker-compose.yml`: `db` (PostgreSQL 16 con las BD `eventos` y `compras`), `rabbitmq`
(`rabbitmq:4-management`, consola en el puerto **15672**), `productor` y `consumidor`.

## Endpoints del productor (puerto 8080)

| Método | Ruta                       | Descripción                                   | Respuestas            |
|--------|----------------------------|-----------------------------------------------|-----------------------|
| GET    | /api/eventos               | Lista los eventos                             | 200                   |
| GET    | /api/eventos/{id}          | Obtiene un evento                             | 200 / 404             |
| POST   | /api/eventos               | Crea un evento y sube su ticket PDF a S3      | 201 / 400 / 502       |
| PUT    | /api/eventos/{id}          | Actualiza el evento y regenera el PDF en S3   | 200 / 400 / 404 / 502 |
| DELETE | /api/eventos/{id}          | Elimina el PDF de S3 y el evento              | 204 / 404 / 502       |
| GET    | /api/eventos/{id}/ticket   | Descarga el ticket PDF desde S3               | 200 / 404 / 502       |

Ejemplo de evento: `{"nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000}`

Si S3 falla (o `S3_BUCKET` no está configurado), la API responde **502** y no guarda cambios en la base de datos.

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
  falla vuelve a la cola. Un mensaje que no es una boleta válida se descarta.

## RabbitMQ

- Exchange directo `compras.exchange`, routing key `compra.resumen`, cola durable `resumenes-compra`. Ambos servicios
  la declaran al conectarse (da igual cuál arranque primero).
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
| Token válido | la respuesta normal del endpoint |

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
Ver la tabla: `docker compose exec db psql -U postgres -d compras -c 'select * from resumenes_compra'`.

| Variable | Uso | Default local |
|----------|-----|---------------|
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | Broker (compose usa `rabbitmq:5672`) | `localhost` / `5672` |
| `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | Credenciales del broker | `eventos` / `eventos` en compose |

## Pruebas con Postman

- `postman_collection.json`: requests sueltos del CRUD, compras/resúmenes y casos de error (`baseUrl` = `http://localhost:8080`,
  `baseUrlConsumidor` = `http://localhost:8081`).
  Usa la misma autenticación que la colección Exp2: `postman collection run postman_collection.json -e postman_env_Exp2.local.json`.
- `postman_collection_Exp2.json`: ciclo completo encadenado a través del API Gateway (`baseUrl` = `https://2mbsffui99.execute-api.us-east-1.amazonaws.com/DEV`, stage `DEV`, que reenvía a la EC2 `http://100.61.249.100:8080`).
  POST sin token (401) → GET sin token (401) → crear → listar → obtener → descargar PDF → actualizar → descargar PDF actualizado →
  vaciar cola → comprar sin token (401) → comprar (202) → cantidad 0 (400) → evento inexistente (404) → consumir sin token (401) →
  consumir (201, misma boleta) → cola vacía (204) → listar/obtener resúmenes → resumen inexistente (404) → eliminar → 404.
  `baseUrlConsumidor` apunta también al API Gateway (rutas `/api/resumenes*` hacia el puerto 8081 de la EC2).
  Valida el PDF (`Content-Type`, `Content-Disposition`, firma `%PDF`, que cambie tras el PUT).
  - **Autenticación**: todas las rutas exigen el JWT de Azure (ver *Seguridad*).
    La colección usa OAuth 2.0 *Client Credentials* (variables `tokenUrl`, `clientId`, `scope`); un pre-request
    obtiene el token y lo reutiliza hasta que expira.
  - El **Client Secret no se versiona**: va en `postman_env_Exp2.local.json` (ignorado por git), con la variable
    `clientSecret`. Importarlo en Postman y seleccionarlo como environment.
  Ejecutar con *Run collection* o `postman collection run postman_collection_Exp2.json -e postman_env_Exp2.local.json`.
- `postman_collection_RabbitMQ.json`: pruebas de RabbitMQ (37 requests). Usa la API de gestión de la consola
  (`rabbitApi` = `http://100.61.249.100:15672/api`, Basic Auth `rabbitUser`/`rabbitPassword`) para crear y verificar el
  exchange, la cola y el binding, mirar mensajes sin consumirlos y publicar boletas a mano (válida, repetida, inválida,
  routing key equivocada), y el API Gateway para comprar y consumir. `rabbitPassword` (valor del secret
  `RABBITMQ_PASSWORD`) va en `postman_env_Exp2.local.json`, nunca en la colección.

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
