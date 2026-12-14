# Quickstart: roles de Azure (feature 004)

> Configurar Azure **antes de desplegar a `main`**: con el código nuevo, un token sin roles recibe 403 en todo.

## 1. Azure (portal)

### A. Entrar al tenant correcto
1. Abrir https://portal.azure.com con la cuenta administradora del tenant.
2. Ir a ⚙ *Settings* (arriba a la derecha) → *Directories + subscriptions*, elegir **Duoc9b**
   (`Duoc9b.onmicrosoft.com`) y pulsar *Switch*.
3. Abrir **Microsoft Entra ID** (en un tenant B2C, **Azure AD B2C**) → **App registrations** → pestaña
   **All applications**.
4. Abrir la app con *Application (client) ID* `4136d298-a33e-4e61-b0e7-56bdff1ba567`. Es la API y, a la vez, el
   cliente que usa Postman hoy.

### B. Crear los 2 roles en la app de la API
1. En el menú izquierdo, ir a **App roles** → **+ Create app role**.
2. Completar el primer rol:

   | Campo | Valor |
   |-------|-------|
   | Display name | `Gestor de eventos` |
   | Allowed member types | **Applications** |
   | Value | `Eventos.Gestionar` |
   | Description | `Usa todos los endpoints excepto la descarga de tickets` |
   | Enable this app role | marcado |

   - *Allowed member types* va en **Applications** porque el flujo es client credentials, sin usuarios.
   - *Value* se escribe exacto: es lo que llega en el claim `roles`.

   Pulsar **Apply**.
3. Pulsar de nuevo **+ Create app role** y completar el segundo:
   - *Display name*: `Descargador de tickets`
   - *Allowed member types*: **Applications**
   - *Value*: `Tickets.Descargar`
   - *Description*: `Solo descarga tickets`
   - habilitado

   Pulsar **Apply**.
4. Comprobar que los dos roles aparecen como *Enabled*.
5. En **Manifest**, revisar que diga `"accessTokenAcceptedVersion": 2` (o `requestedAccessTokenVersion: 2`).
6. En **Expose an API**, revisar que siga el *Application ID URI*
   `https://Duoc9b.onmicrosoft.com/4136d298-a33e-4e61-b0e7-56bdff1ba567`.

### C. Asignar `Eventos.Gestionar` al cliente actual (la misma app)
1. En la misma app, ir a **API permissions** → **+ Add a permission**.
2. Abrir la pestaña **My APIs** y elegir la propia app. Si no aparece, usar **APIs my organization uses** y
   buscar por nombre o por `4136d298`.
3. Elegir **Application permissions** (no *Delegated*), marcar `Eventos.Gestionar` y pulsar **Add permissions**.
4. Pulsar **Grant admin consent for Duoc9b** → **Yes**.
   - En *Status* debe aparecer el check verde *Granted for Duoc9b*.
   - Sin este consentimiento, el token no trae el rol.

### D. Crear el cliente "eventos-descargador"
1. En **App registrations**, pulsar **+ New registration** y completar:
   - *Name*: `eventos-descargador`
   - *Supported account types*: *Accounts in this organizational directory only* (en B2C, la opción
     equivalente de un solo tenant)
   - *Redirect URI*: vacío

   Pulsar **Register**.
2. En **Overview**, copiar el **Application (client) ID**. Va en `clientIdDescargador` del environment local de
   Postman.
3. Crear el secreto:
   1. Ir a **Certificates & secrets** → **Client secrets** → **+ New client secret**.
   2. *Description* `postman`, *Expires* 180 días → **Add**.
   3. Copiar **Value** de inmediato: solo se muestra una vez.
   4. Guardarlo en `clientSecretDescargador` de `postman_env_Exp2.local.json`. **Nunca en el repositorio.**
4. Ir a **API permissions**:
   1. Opcional: quitar `Microsoft Graph / User.Read` (⋯ → *Remove permission*).
   2. **+ Add a permission** → **APIs my organization uses** → buscar la app de la API.
   3. Elegir **Application permissions**, marcar `Tickets.Descargar` y pulsar **Add permissions**.
5. Pulsar **Grant admin consent for Duoc9b** → **Yes**. El estado debe quedar en *Granted*.

### E. Verificar los tokens
1. Pedir un token con cada cliente. Ambos usan el mismo `tokenUrl` y el mismo `scope`:
   `https://Duoc9b.onmicrosoft.com/4136d298-a33e-4e61-b0e7-56bdff1ba567/.default`.
   - En Postman: borrar el *Current value* de `accessToken` y de `accessTokenDescargador` y ejecutar cualquier
     request.
2. Pegar cada token en https://jwt.ms y comprobar:

   | Claim | Cliente gestor | Cliente descargador |
   |-------|----------------|---------------------|
   | `roles` | `["Eventos.Gestionar"]` | `["Tickets.Descargar"]` |
   | `aud` | `4136d298-…` | `4136d298-…` |
   | `iss` | `https://login.microsoftonline.com/148bf1e2-…/v2.0` | igual |

   El API Gateway acepta ambos tokens sin cambios.
3. Si falta `roles`, revisar:
   - que se haya dado el *admin consent*;
   - que el permiso sea *Application* y no *Delegated*;
   - que el token sea nuevo (los tokens anteriores no traen el rol).
4. Para el Word de entrega, tomar capturas de:
   - **App roles**;
   - **API permissions** de cada app, con el estado *Granted*;
   - los dos tokens en jwt.ms.

## 2. Pruebas automáticas
```bash
(cd ms-productor && ./mvnw test)    # 38 pruebas (RolesTest: 9)
(cd ms-consumidor && ./mvnw test)   # 16 pruebas (RolesTest: 3)
```

## 3. En la EC2 (por el API Gateway)
1. Reimportar `postman_collection_Exp2.json` y completar `clientIdDescargador` y `clientSecretDescargador` en el
   environment.
2. Ejecutar *Run collection*. Debe terminar con 0 fallos:
   - 04, 06 y 09 descargan con el token del descargador (200 / 200 / 404);
   - 06r1–06r5 responden 403.
3. Ejecutar `postman_collection_RabbitMQ.json`: sigue en 0 fallos (solo usa el rol gestor).
4. Comprobar el acceso directo a la EC2: `curl -i -H "Authorization: Bearer <token descargador>"
   http://<IP>:8080/api/eventos` debe responder `403` con `WWW-Authenticate: Bearer error="insufficient_scope"`.
