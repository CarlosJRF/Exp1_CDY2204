# Contrato HTTP: autenticación de `/api/eventos`

Aplica a las 6 rutas (y a cualquier otra ruta del servicio). Los cuerpos y códigos de negocio de cada
endpoint no cambian; ver la tabla de endpoints en `CLAUDE.md`.

## Petición

```
Authorization: Bearer <access_token emitido por el IDaaS>
```

El token se obtiene con OAuth 2.0 *client credentials*:

```
POST https://login.microsoftonline.com/common/oauth2/v2.0/token
Content-Type: application/x-www-form-urlencoded

grant_type=client_credentials&client_id=<clientId>&client_secret=<secret>&scope=https://Duoc9b.onmicrosoft.com/<clientId>/.default
```

## Respuestas de seguridad

| Caso | Código | Cabecera | Cuerpo |
|------|--------|----------|--------|
| Sin cabecera `Authorization` o esquema distinto de `Bearer` | 401 | `WWW-Authenticate: Bearer` | vacío |
| Token mal formado, firma inválida, expirado, otro `iss` u otra `aud` | 401 | `WWW-Authenticate: Bearer error="invalid_token", error_description="..."` | vacío |
| Ruta inexistente sin token | 401 | `WWW-Authenticate: Bearer` | vacío |
| IDaaS no disponible para verificar | 500 (research R5, opción A) | — | — |
| Token válido | el código del endpoint (200/201/204/400/404/502) | — | igual que hoy |

## Delante del servicio: API Gateway

El JWT Authorizer del API Gateway aplica las mismas reglas de emisor/audiencia y responde
`401 {"message":"Unauthorized"}` antes de llegar al servicio. Esta feature no lo modifica.
