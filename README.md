# Eventos API (Exp2)

Microservicio (Java 21 + Spring Boot + PostgreSQL) con CRUD de eventos. Al crear un evento se genera su
**ticket PDF** y se guarda en **AWS S3** con la clave `evento{id}/ticket.pdf`; el PDF se puede descargar desde la API.

## Endpoints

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

## Seguridad

Todas las rutas exigen `Authorization: Bearer <token>` con un JWT emitido por Azure (Entra ID, tenant Duoc9b).
La validación ocurre en dos capas:

1. **API Gateway** (HTTP API, stage `DEV`): JWT Authorizer en las 6 rutas.
2. **Microservicio**: Spring Security como OAuth2 Resource Server (`config/SecurityConfig`) valida firma (JWKS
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

Pruebas automatizadas de seguridad (no requieren Azure, BD ni S3): `./mvnw test`.

## Ejecutar localmente

```bash
export S3_BUCKET=<tu-bucket>
export AWS_ACCESS_KEY_ID=... AWS_SECRET_ACCESS_KEY=... AWS_SESSION_TOKEN=...   # credenciales del Learner Lab
docker compose up -d --build
```

La API queda en `http://localhost:8080`.

## Pruebas con Postman

- `postman_collection.json`: requests sueltos del CRUD y casos de error (`baseUrl` = `http://localhost:8080`).
  Usa la misma autenticación que la colección Exp2: `postman collection run postman_collection.json -e postman_env_Exp2.local.json`.
- `postman_collection_Exp2.json`: ciclo completo encadenado a través del API Gateway (`baseUrl` = `https://2mbsffui99.execute-api.us-east-1.amazonaws.com/DEV`, stage `DEV`, que reenvía a la EC2 `http://100.61.249.100:8080`).
  POST sin token (401) → GET sin token (401) → crear → listar → obtener → descargar PDF → actualizar → descargar PDF actualizado → eliminar → 404.
  Valida el PDF (`Content-Type`, `Content-Disposition`, firma `%PDF`, que cambie tras el PUT).
  - **Autenticación**: todas las rutas exigen el JWT de Azure (ver *Seguridad*).
    La colección usa OAuth 2.0 *Client Credentials* (variables `tokenUrl`, `clientId`, `scope`); un pre-request
    obtiene el token y lo reutiliza hasta que expira.
  - El **Client Secret no se versiona**: va en `postman_env_Exp2.local.json` (ignorado por git), con la variable
    `clientSecret`. Importarlo en Postman y seleccionarlo como environment.
  Ejecutar con *Run collection* o `postman collection run postman_collection_Exp2.json -e postman_env_Exp2.local.json`.

## Despliegue

Cada push a la rama **`Exp2`** ejecuta `.github/workflows/deploy.yml`, que:
1. Construye la imagen Docker y la publica en Docker Hub (`<usuario>/eventos:latest`).
2. Se conecta por SSH a la EC2, instala Docker si falta y levanta la app y PostgreSQL con `docker compose`.
   En cada despliegue se ejecuta `docker compose down -v`, por lo que **la base de datos se reinicia**.

La EC2 debe tener el rol `LabInstanceProfile` (acceso a S3 sin llaves) y *Metadata response hop limit* = 2.

Secrets requeridos en el repositorio: `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `EC2_HOST`, `EC2_USER`,
`EC2_SSH_KEY`, `DB_PASSWORD`, `S3_BUCKET`.

GitHub Variables opcionales (no son secretos): `JWT_ISSUER_URI`, `JWT_AUDIENCE`. Si no existen se usan los defaults.
