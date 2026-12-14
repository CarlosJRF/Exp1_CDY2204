# Feature Specification: Validación de JWT del IDaaS en el microservicio (Resource Server)

**Feature Branch**: `development` (sin rama propia; se fusiona en `Exp2` tras validar)

**Created**: 2026-11-30

**Status**: Draft

**Input**: User description: "Incorporar Spring Security como OAuth2 Resource Server al microservicio de eventos para que valide los JWT emitidos por el IDaaS (Azure / Entra ID B2C, tenant Duoc9b), como defensa en profundidad detrás del API Gateway HTTP API (stage DEV) que ya tiene un JWT Authorizer en las 6 rutas. Las 6 rutas exigen un JWT válido (firma, issuer, audience, expiración); sin token o token inválido → 401; API stateless; issuer y audience configurables por variables de entorno; workflow y docker-compose pasan esas variables; los códigos existentes no cambian con token válido; actualizar README, CLAUDE.md, colecciones Postman y tests. Fuera de alcance: roles/scopes, login, nuevos endpoints, cambios al API Gateway. Criterio de éxito: la EC2 :8080 sin token responde 401 y la colección Exp2 pasa completa a través del gateway."

## Contexto

Hoy la autenticación existe **solo en el API Gateway**: su JWT Authorizer rechaza con 401 las peticiones sin
token válido en las 6 rutas. Sin embargo, el microservicio también es alcanzable directamente en la IP elástica
de la EC2 (puerto 8080) y ahí acepta cualquier petición sin credenciales, lo que permite saltarse el gateway.

Esta feature hace que **el propio microservicio** verifique el token del IDaaS en cada petición (defensa en
profundidad), de modo que el acceso directo quede igual de protegido que el acceso por el gateway.

Datos verificados del token que emite el IDaaS (flujo *client credentials*):

| Claim | Valor |
|-------|-------|
| Emisor (`iss`) | `https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0` |
| Audiencia (`aud`) | `4136d298-a33e-4e61-b0e7-56bdff1ba567` |
| Versión (`ver`) | `2.0` |
| Scopes / roles | No incluye `scp` ni `roles` |

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Bloquear el acceso directo sin token (Priority: P1)

Un cliente que conoce la IP de la EC2 intenta usar la API directamente (sin pasar por el API Gateway) y sin
token, o con un token falso. El microservicio rechaza la petición sin ejecutar ninguna operación.

**Why this priority**: es la brecha de seguridad actual; cerrarla es el objetivo principal de la feature.

**Independent Test**: llamar a cada una de las 6 rutas directamente en `http://<EC2>:8080` sin token y con un
token inválido; todas deben responder 401 y la base de datos y el bucket no deben cambiar.

**Acceptance Scenarios**:

1. **Given** el servicio desplegado, **When** se llama a cualquiera de las 6 rutas sin cabecera `Authorization`,
   **Then** responde 401 y no crea, modifica, borra ni devuelve datos.
2. **Given** el servicio desplegado, **When** se envía un token mal formado o con firma inválida,
   **Then** responde 401.
3. **Given** un `POST` sin token, **When** se consulta luego la lista de eventos con un token válido,
   **Then** no aparece ningún evento nuevo ni un PDF nuevo en el bucket.

---

### User Story 2 - Operar normalmente con un token válido del IDaaS (Priority: P1)

Un cliente obtiene un token del IDaaS (client credentials) y usa la API, ya sea a través del API Gateway o
directamente. Todas las operaciones del CRUD y la descarga del ticket funcionan igual que antes.

**Why this priority**: la seguridad no debe romper la funcionalidad existente; sin esto la feature no es aceptable.

**Independent Test**: ejecutar `postman_collection_Exp2.json` a través del API Gateway con el environment local;
debe pasar completa.

**Acceptance Scenarios**:

1. **Given** un token válido del IDaaS, **When** se ejecuta el ciclo crear → listar → obtener → descargar PDF →
   actualizar → descargar PDF → eliminar, **Then** las respuestas son 201, 200, 200, 200, 200, 200, 204.
2. **Given** un token válido, **When** se envía un body inválido, se pide un id inexistente o falla S3,
   **Then** las respuestas siguen siendo 400, 404 y 502 respectivamente.
3. **Given** un token válido, **When** se llama directamente a la EC2 :8080, **Then** el resultado es el mismo que
   a través del gateway.

---

### User Story 3 - Rechazar tokens que no son para este servicio (Priority: P2)

Un cliente presenta un token con firma válida pero que no corresponde a este servicio: expirado, emitido por
otro emisor (otro tenant) o para otra audiencia (otra aplicación). El servicio lo rechaza.

**Why this priority**: evita que tokens legítimos de otras aplicaciones o tenants den acceso; es parte de una
validación completa, pero el riesgo principal ya lo cubre la US1.

**Independent Test**: pruebas automatizadas con tokens firmados de prueba que varían un claim a la vez
(expiración, emisor, audiencia); todas deben dar 401.

**Acceptance Scenarios**:

1. **Given** un token expirado, **When** se llama a cualquier ruta, **Then** responde 401.
2. **Given** un token con emisor distinto al configurado, **When** se llama a cualquier ruta, **Then** responde 401.
3. **Given** un token con audiencia distinta a la configurada, **When** se llama a cualquier ruta, **Then** responde 401.

---

### User Story 4 - Configurar emisor y audiencia sin tocar el código (Priority: P3)

Quien despliega el servicio define el emisor y la audiencia esperados mediante variables de entorno, tanto en
local (docker compose) como en la EC2 (workflow de GitHub Actions), sin incluir secretos en el repositorio.

**Why this priority**: necesario para operar en varios entornos y para cumplir la constitución (sin secretos en
el código), pero los valores por defecto ya permiten operar con el tenant actual.

**Independent Test**: desplegar con un valor de audiencia distinto y comprobar que los tokens actuales pasan a
ser rechazados (401); restaurar el valor y comprobar que vuelven a aceptarse.

**Acceptance Scenarios**:

1. **Given** las variables de emisor y audiencia definidas en el entorno, **When** arranca el servicio,
   **Then** valida los tokens contra esos valores.
2. **Given** las variables no definidas, **When** arranca el servicio, **Then** usa los valores por defecto del
   tenant Duoc9b documentados en este spec.

---

### Edge Cases

- **Cabecera con esquema distinto** (`Authorization: Basic ...`) o `Bearer` sin token → 401.
- **Token válido para el gateway pero llamada directa a la EC2** → se acepta (mismo emisor y audiencia).
- **IDaaS no disponible** al obtener las claves públicas de verificación → la petición se rechaza con un error
  del servidor (500, comportamiento por defecto del framework); nunca se acepta un token que no pudo verificarse.
  (Decidido por el usuario el 2026-11-30: opción A de research R5.)
- **Rotación de claves del IDaaS** → el servicio obtiene las claves nuevas sin reiniciarse.
- **Petición sin token a una ruta inexistente** → 401 (no se revela qué rutas existen).
- **Errores de negocio con token válido** (400/404/502) mantienen su formato y código actual.
- **Diferencia de reloj** entre la EC2 y el IDaaS → se tolera un margen pequeño (del orden de 1 minuto) al
  evaluar la expiración.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: El servicio MUST exigir un token de acceso del IDaaS (esquema `Bearer`) en las 6 rutas de
  `/api/eventos`: listar, obtener, crear, actualizar, eliminar y descargar ticket.
- **FR-002**: El servicio MUST verificar en cada petición la firma del token con las claves públicas publicadas
  por el IDaaS, su emisor, su audiencia y su vigencia (expiración y "no antes de").
- **FR-003**: El servicio MUST responder **401** con la cabecera `WWW-Authenticate: Bearer` cuando falta el token
  o este es inválido, sin ejecutar la operación ni exponer detalles internos.
- **FR-004**: Con un token válido, el servicio MUST conservar exactamente los códigos y cuerpos de respuesta
  actuales (200/201/204/400/404/502) de cada endpoint.
- **FR-005**: El servicio MUST ser *stateless*: no crea sesiones ni cookies, y no aplica protección CSRF (no hay
  navegador ni formularios).
- **FR-006**: El emisor y la audiencia esperados MUST configurarse por variables de entorno, con valores por
  defecto iguales a los del tenant Duoc9b indicados en el Contexto.
- **FR-007**: El servicio MUST NOT requerir ni almacenar secretos del IDaaS (client secret) para validar tokens.
- **FR-008**: `docker-compose.yml` y el workflow de despliegue MUST pasar las variables de emisor y audiencia al
  contenedor.
- **FR-009**: No se agrega autorización por roles ni scopes: cualquier token válido para la audiencia del servicio
  tiene acceso a las 6 rutas. *(Reemplazado por la feature `specs/004-roles-azure`, constitución 3.1.0: las rutas
  exigen el App role `Tickets.Descargar` o `Eventos.Gestionar`.)*
- **FR-010**: MUST existir pruebas automatizadas que verifiquen: 401 sin token, 401 con token expirado, de otro
  emisor y de otra audiencia, y acceso correcto con token válido, sin depender del IDaaS real.
- **FR-011**: README, CLAUDE.md y las colecciones Postman MUST documentar que todas las rutas requieren token, cómo
  obtenerlo y las nuevas variables de entorno. `postman_collection.json` (local) MUST poder autenticarse igual
  que la de Exp2.

### Key Entities

- **Token de acceso**: credencial emitida por el IDaaS al cliente. Atributos relevantes: emisor, audiencia,
  expiración, firma. No se persiste en el servicio.
- **Configuración de confianza**: emisor y audiencia aceptados por el servicio; definen qué tokens son válidos.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: El 100 % de las peticiones directas a la EC2 (puerto 8080) sin token o con token inválido, en las
  6 rutas, responden 401.
- **SC-002**: `postman_collection_Exp2.json` ejecutada a través del API Gateway pasa con 0 assertions fallidas.
- **SC-003**: Las pruebas automatizadas de seguridad cubren los 4 casos de rechazo (sin token, expirado, otro
  emisor, otra audiencia) y el caso válido, y pasan sin conexión al IDaaS.
- **SC-004**: El repositorio y la imagen Docker no contienen ningún secreto del IDaaS (verificable por búsqueda).
- **SC-005**: Un operador puede cambiar emisor o audiencia solo editando variables de entorno, sin recompilar.

## Assumptions

- La capa de seguridad se implementa con Spring Security como OAuth2 Resource Server (lo exige la constitución,
  principio IV); el resto del spec no depende de ese detalle.
- El IDaaS publica sus claves de firma en el endpoint de metadatos estándar del emisor; la EC2 tiene salida a
  internet para consultarlo.
- Los valores de emisor y audiencia no son secretos (aparecen en cualquier token), por lo que pueden quedar como
  valores por defecto en la configuración y como variables no secretas en el workflow.
- El API Gateway y su JWT Authorizer quedan tal como están; esta feature no los modifica.
- No hay tests en el repositorio actualmente; esta feature agrega las primeras pruebas automatizadas (de seguridad).
- Ninguna ruta pública queda abierta (no hay health check expuesto); si en el futuro se necesitara, será otra feature.
- El flujo de desarrollo es `development` → validación → merge a `Exp2` (despliegue), según CLAUDE.md.
