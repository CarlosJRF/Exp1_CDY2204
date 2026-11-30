# Data Model: Validación de JWT del IDaaS

Esta feature **no modifica** la entidad `Evento` ni la base de datos. Los elementos de datos son transitorios
(el token) o de configuración.

## Token de acceso (JWT, no se persiste)

| Claim | Regla de validación | Origen del valor esperado |
|-------|--------------------|---------------------------|
| firma (`kid`, RS256) | Debe verificarse con una clave del JWKS del IDaaS | `jwks_uri` obtenido por discovery del emisor |
| `iss` | Igual a la configuración de emisor | `JWT_ISSUER_URI` |
| `aud` | Debe contener la audiencia configurada | `JWT_AUDIENCE` |
| `exp` | Debe ser futuro (tolerancia 60 s) | — |
| `nbf` | Si existe, debe ser pasado (tolerancia 60 s) | — |
| `scp` / `roles` | No se evalúan (fuera de alcance) | — |

Estados de una petición: `sin token` → 401 · `token inválido` (cualquier regla falla) → 401 ·
`IDaaS no disponible` → 500 (research R5, opción A) · `token válido` → la petición sigue al controlador sin cambios.

## Configuración de confianza

| Variable de entorno | Propiedad Spring | Default | Secreto |
|---------------------|------------------|---------|---------|
| `JWT_ISSUER_URI` | `spring.security.oauth2.resourceserver.jwt.issuer-uri` | `https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0` | No |
| `JWT_AUDIENCE` | `spring.security.oauth2.resourceserver.jwt.audiences` | `4136d298-a33e-4e61-b0e7-56bdff1ba567` | No |

El servicio no recibe ni almacena el client secret (FR-007).
