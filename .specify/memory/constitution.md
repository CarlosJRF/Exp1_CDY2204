<!--
Sync Impact Report
- Versión: 3.0.0 → 3.1.0 (MINOR)
- Cambio: feature 004-roles-azure. Se agrega autorización por roles (App roles de Azure) a los dos
  microservicios, requerida por las instrucciones de la Exp3 (antes fuera de alcance, spec 001 FR-009).
- Principios modificados:
  - IV. Seguridad → se amplía con la autorización por roles (Tickets.Descargar / Eventos.Gestionar,
    separación estricta, 403 sin el rol; el API Gateway autentica y Spring aplica los roles).
- Secciones modificadas: flujo de trabajo (pruebas de roles), deuda técnica.
- Archivos a alinear (en la feature 004): CLAUDE.md, README.md, colecciones Postman, guías.
-->
# Constitución — Microservicios de Eventos, Tickets y Resúmenes de Compra con RabbitMQ (CDY2204)

## Core Principles

### I. Alcance estricto y simplicidad

- El sistema implementa SOLO:
  - en **ms-productor**: el CRUD de eventos (`/api/eventos`), donde POST y PUT **publican** una
    solicitud de ticket en la cola `tickets-evento` y responden **202** (el productor no guarda el
    evento ni genera el PDF), mientras que GET, DELETE y la descarga del ticket son síncronos; y la
    creación del resumen de compra (`POST /api/compras`), que se publica en RabbitMQ;
  - en **ms-consumidor**: el procesamiento automático de la cola `tickets-evento`
    (`@RabbitListener`, sin endpoint), el consumo bajo demanda de un resumen
    (`POST /api/resumenes/consumir`) y su consulta (`GET /api/resumenes`, `GET /api/resumenes/{id}`).
- Cualquier endpoint, dependencia o componente nuevo MUST nacer de una especificación SDD
  aprobada por el usuario.
- MUST NOT agregarse sobreingeniería: abstracciones, capas, patrones o librerías que la
  especificación vigente no exija.
- Las mejoras detectadas que no fueron pedidas MUST presentarse como **sugerencias** para que el
  usuario las revise; MUST NOT implementarse por iniciativa propia.

**Razón**: es un proyecto académico que debe servir de base estable y comprensible para
practicar API Gateway, IDaaS y mensajería con colas.

### II. Dos microservicios en capas

- El repositorio contiene dos microservicios independientes, cada uno con su `pom.xml`,
  `Dockerfile` e imagen:
  - `ms-productor/` (paquete `cl.duoc.eventos`, puerto 8080);
  - `ms-consumidor/` (paquete `cl.duoc.resumenes`, puerto 8081).
- Cada uno sigue capas `controller → service → repository/model`; en el consumidor el listener
  de la cola es un punto de entrada equivalente a un controller. Los puntos de entrada solo
  reciben y delegan; los services concentran la lógica y las transacciones.
- Productor y consumidor de mensajes son componentes distintos:
  - productor: `TicketPdfService` es la **única** clase que accede a S3 (solo descarga y borra);
    un único service publica las solicitudes de ticket y `CompraService` es el único que publica
    boletas. El productor NO persiste eventos nuevos ni compras;
  - consumidor: `TicketListener` recibe las solicitudes y delega en `TicketService`
    (transaccional: BD + PDF + S3); `ResumenCompraService` extrae boletas bajo demanda
    (`basicGet` con ack manual) y las confirma solo después de guardarlas.
- Los servicios no se llaman entre sí por HTTP: solo se comunican a través de la cola.
- Estilo obligatorio: inyección por constructor, `ResponseStatusException` para los errores
  HTTP, sin Lombok, con comentarios breves en español.

**Razón**: la separación por responsabilidades y el desacople por cola hacen el sistema fácil de
probar, de entender y de extender.

### III. Consistencia de los datos

- Ambos servicios usan la **misma BD `eventos`** (PostgreSQL): tablas `eventos` y
  `resumenes_compra`. Los datos del evento (`nombre`, `fecha`, `precio`) MUST vivir en BD; solo el
  PDF va a S3, con la clave `evento{id}/ticket.pdf`, generado en memoria con PDFBox. No se usa
  disco ni EFS.
- Consumidor (tickets): crear/actualizar el evento, generar el PDF y subirlo MUST ocurrir en una
  transacción; si cualquier paso falla, la BD MUST revertirse y el mensaje MUST rechazarse sin
  requeue (va a la DLQ).
- Productor: DELETE borra el PDF de S3 y el evento; si S3 falla responde **502** y la BD se
  revierte. Si RabbitMQ no acepta una solicitud o boleta, la petición MUST responder **502**.
- Consumidor (resúmenes): si el guardado falla, la boleta MUST devolverse a la cola (no se
  pierde) y la respuesta es **502**; una boleta inválida se rechaza sin requeue (va a la DLQ).

**Razón**: el ticket descargable debe corresponder al evento registrado y ningún mensaje
publicado debe perderse sin dejar registro.

### IV. Seguridad: Spring Security + IDaaS, sin secretos en el código

- Ambos microservicios MUST implementarse como **OAuth2 Resource Server** (Spring Security) que
  valida los JWT del IDaaS (Azure). API Gateway se ubica delante de ambos.
- MUST NOT incluirse credenciales en el código, en la imagen ni en el repositorio:
  - en la EC2, AWS se accede con el rol `LabInstanceProfile` (cadena de credenciales por
    defecto, IMDS con hop limit 2), en ambos servicios;
  - los secretos de despliegue (incluida la clave de RabbitMQ) viven en GitHub Secrets y en el
    `.env` de la EC2 (permisos 600). El usuario `guest` de RabbitMQ no se usa.

- **Autorización por roles** (feature 004): el IDaaS define 2 *App roles* (tipo Applications) en la
  app de la API, que llegan en el claim `roles` del token y Spring usa como `ROLE_<valor>`:
  - `Tickets.Descargar`: MUST permitir solo `GET /api/eventos/{id}/ticket`;
  - `Eventos.Gestionar`: MUST permitir todas las demás rutas de ambos servicios y MUST NOT permitir
    la descarga (separación estricta);
  - un token válido sin el rol de la ruta MUST responder **403** (sin token o token inválido: 401).
  - Los roles los aplica Spring Security en cada servicio. El JWT Authorizer del API Gateway (HTTP API)
    solo evalúa scopes, por lo que autentica (firma, emisor, audiencia) sin revisar roles.

**Razón**: centralizar la identidad en el IDaaS y no exponer secretos es la práctica cloud que
el curso evalúa; los roles son un requisito explícito de la Exp3.

### V. Comportamiento del asistente (Claude)

- **No trabajar bajo supuestos**: ante cualquier duda (requisito, alcance, dato faltante), MUST
  preguntar al usuario antes de actuar.
- **Conflictos con la constitución**: si un cambio pedido contradice esta constitución, MUST
  avisarse al usuario antes de ejecutarlo, para que decida si se modifica la constitución o se
  descarta el cambio.
- **Mantenerse dentro de las instrucciones**: hacer exactamente lo pedido, sin ampliar el
  alcance. Las mejoras posibles se entregan como sugerencias (ver Principio I).
- Responder y documentar siempre en español.

**Razón**: el usuario conserva el control de las decisiones y evita cambios no revisados.

### VI. Trazabilidad de fallos (DLQ y logs)

- Cada cola principal (`tickets-evento`, `resumenes-compra`) MUST declararse con
  `x-dead-letter-exchange=dlx.exchange` y su routing key; el broker envía los mensajes rechazados
  a `tickets-evento.dlq` y `resumenes-compra.dlq`.
- Las DLQ MUST NOT tener productor ni consumidor en el código: son un registro de auditoría que se
  revisa en la consola o la API de gestión de RabbitMQ (header `x-death`).
- Los errores simulados se provocan publicando mensajes inválidos a mano desde Postman (API de
  gestión de RabbitMQ); MUST NOT agregarse código de simulación en los servicios.
- Cada paso del flujo (publicación, recepción, BD, PDF, S3, ack y rechazo a DLQ) MUST dejar una
  línea de log (SLF4J) en la consola, legible con `docker compose logs`.

**Razón**: demostrar y auditar los fallos de la mensajería es un requisito de la evaluación.

## Stack tecnológico y flujo de ejecución

**Stack aprobado** (cambiarlo requiere enmendar esta constitución):

| Capa | Tecnología |
|------|------------|
| Lenguaje | Java 21 |
| Framework | Spring Boot 4.1.x (webmvc, data-jpa, validation, amqp) |
| Seguridad | Spring Security (OAuth2 Resource Server, JWT del IDaaS) |
| Mensajería | RabbitMQ 4 (`rabbitmq:4-management`) con Spring AMQP |
| Build | Maven (wrapper `mvnw`, uno por microservicio) |
| Base de datos | PostgreSQL 16 vía Spring Data JPA / Hibernate (una BD `eventos`) |
| Almacenamiento | AWS SDK v2: S3 (ambos servicios) |
| PDF | Apache PDFBox 3.x (solo consumidor) |
| Infraestructura | Docker (multi-stage), Docker Compose, GitHub Actions, EC2 en AWS Academy Learner Lab (`us-east-1`) |
| Metodología | Spec-Driven Development con Spec Kit |

**Puntos de entrada**:

- `EventosApplication.main` (ms-productor, puerto 8080) y `ResumenesApplication.main`
  (ms-consumidor, puerto 8081).
- Contenedores: `java -jar app.jar`, con límite de heap por JVM.
- Despliegue: un push a `main` dispara `.github/workflows/deploy.yml`. El job `build-push`
  publica las imágenes `ms-productor` y `ms-consumidor` en Docker Hub; el job `deploy` entra a la
  EC2 por SSH, asegura un swap de 2 GB y ejecuta `down -v`, `compose pull` y `up -d`. La consola
  de RabbitMQ (15672) queda publicada, protegida por usuario y clave del secret.

**Flujo de mensajería**:

1. `POST /api/eventos` / `PUT /api/eventos/{id}` (productor): valida el JWT y el body (PUT: 404 si
   no existe), publica una `SolicitudTicket` (`CREAR`/`ACTUALIZAR`) en `tickets-evento` y responde
   202, o 502 si RabbitMQ falla.
2. `TicketListener` (consumidor, automático): crea o actualiza el evento, genera el PDF y lo sube a
   S3 en una transacción; ack si todo sale bien, rechazo → `tickets-evento.dlq` si algo falla.
3. `POST /api/compras` (productor): busca el evento (404), arma la boleta y la publica en
   `resumenes-compra`. Responde 202 con la boleta, o 502.
4. `POST /api/resumenes/consumir` (consumidor): extrae una boleta, la guarda en
   `resumenes_compra` y confirma (ack). Responde 201, 200 si ya estaba, 204 si la cola está vacía
   o 502; una boleta inválida va a `resumenes-compra.dlq`.

**Configuración**: solo mediante variables de entorno (`DB_URL`, `DB_USER`, `DB_PASSWORD`,
`S3_BUCKET`, `AWS_REGION` —ambos servicios—, `JWT_ISSUER_URI`, `JWT_AUDIENCE`, `RABBITMQ_HOST`,
`RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD`).

## Flujo de trabajo y calidad

- **Ramas**:
  - `main` es la rama principal y la única que despliega;
  - las features nuevas se desarrollan, prueban y validan en `development`;
  - después se fusionan en `main`;
  - MUST NOT hacerse merge a `main` sin la validación previa en `development`;
  - `Exp2` queda como referencia histórica y ya no despliega.
- **SDD**: cada feature sigue `specify → (clarify) → plan → tasks → implement`, y MUST
  verificarse contra esta constitución en el plan.
- **Pruebas**: cada microservicio mantiene sus pruebas de seguridad (`./mvnw test`), incluidas
  las de roles (403), que corren sin Azure, BD, S3 ni RabbitMQ.
- **Documentación**: `README.md`, `CLAUDE.md` y las colecciones Postman MUST actualizarse con
  cada cambio de endpoints o de la topología de colas.
- **Deuda técnica conocida**: se registra como sugerencias. Solo se aborda si el usuario la
  aprueba como feature.
  - No hay reintentos antes de la DLQ: un fallo transitorio (p. ej. S3 caído) también termina en
    la DLQ y hay que republicar a mano.
  - El 202 de POST no trae el id del evento (lo asigna el consumidor); el cliente lo busca en el listado.
  - Si S3 sube el PDF pero el commit de BD falla, queda un PDF huérfano en S3.
  - Borrar en S3 antes del commit (DELETE) puede dejar BD y S3 inconsistentes si el commit falla.
  - Si el ack al broker falla después de guardar, la boleta puede volver a consumirse (el
    `codigoBoleta` único evita el duplicado en BD pero la petición responde error).
  - Las fuentes Standard14 de PDFBox fallan con caracteres fuera de WinAnsi (el mensaje va a la DLQ).
  - La entidad JPA `Evento` está duplicada en ambos servicios y se usa como DTO en el productor.
  - Las respuestas 502 exponen el mensaje interno del SDK.
  - Se usa `ddl-auto=update` sin migraciones (en ambos servicios sobre la misma BD).
  - Los contenedores corren como root.
  - Los listados no tienen paginación.
  - El API Gateway no aplica los roles (solo autentica): un token del rol equivocado llega a la EC2
    y es Spring quien responde 403.

## Governance

- Esta constitución prevalece sobre cualquier otra práctica. CLAUDE.md la complementa con el
  detalle operativo y MUST mantenerse alineado con ella.
- **Enmiendas**: solo el usuario las aprueba. Toda enmienda MUST actualizar la versión, la fecha
  y el Sync Impact Report.
- **Versionado semántico**:
  - MAJOR: elimina o redefine principios;
  - MINOR: agrega principios o secciones;
  - PATCH: aclaraciones de redacción.
- **Cumplimiento**: cada plan (`/speckit-plan`) y cada análisis (`/speckit-analyze`) MUST
  verificar estos principios. Toda complejidad adicional MUST justificarse y contar con la
  aprobación del usuario.

**Version**: 3.1.0 | **Ratified**: 2026-11-29 | **Last Amended**: 2026-12-14
