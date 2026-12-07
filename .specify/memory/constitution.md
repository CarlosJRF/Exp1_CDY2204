<!--
Sync Impact Report
- Versión: 1.1.0 → 2.0.0 (MAJOR)
- Cambio: Exp3. El sistema pasa de un microservicio a DOS (ms-productor y ms-consumidor) que se
  comunican por RabbitMQ; se redefinen el alcance y la arquitectura.
- Principios modificados:
  - I. Alcance estricto y simplicidad → amplía el alcance (compras → MQ, consumo de resúmenes).
  - II. Arquitectura en capas → "Dos microservicios en capas".
  - III. Consistencia entre BD y S3 → acotado al productor.
  - IV. Seguridad → aplica a ambos servicios; se agregan las credenciales de RabbitMQ.
- Secciones modificadas: Stack tecnológico (RabbitMQ 4 + Spring AMQP), puntos de entrada, flujos,
  configuración, despliegue (dos imágenes, swap 2 GB), deuda técnica.
- Agregado: flujo de mensajería productor → cola → consumidor.
- Archivos a alinear: CLAUDE.md, README.md, docker-compose.yml, .github/workflows/deploy.yml,
  colecciones Postman (se hacen en la feature 002-mq-resumen-compra).
-->
# Constitución — Microservicios de Eventos y Resúmenes de Compra con RabbitMQ (CDY2204)

## Core Principles

### I. Alcance estricto y simplicidad

- El sistema implementa SOLO:
  - en **ms-productor**: el CRUD de eventos, la descarga del ticket PDF (`/api/eventos`) y la
    creación del resumen de compra (`POST /api/compras`), que se publica en RabbitMQ;
  - en **ms-consumidor**: el consumo bajo demanda de un resumen desde la cola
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
- Cada uno sigue capas `controller → service → repository/model`. Los controllers solo exponen
  HTTP y delegan; los services concentran la lógica y las transacciones.
- En el productor: `TicketPdfService` es la **única** clase que accede a S3 y `CompraService` la
  **única** que publica en RabbitMQ. El productor NO persiste las compras.
- En el consumidor: `ResumenCompraService` es la **única** clase que lee de RabbitMQ; extrae un
  mensaje por petición (`basicGet` con ack manual) y lo confirma solo después de guardarlo.
- Los servicios no se llaman entre sí por HTTP: solo se comunican a través de la cola.
- Estilo obligatorio: inyección por constructor, `ResponseStatusException` para los errores
  HTTP, sin Lombok, con comentarios breves en español.

**Razón**: la separación por responsabilidades y el desacople por cola hacen el sistema fácil de
probar, de entender y de extender.

### III. Consistencia de los datos

- Productor: los datos del evento (`nombre`, `fecha`, `precio`) MUST vivir en PostgreSQL (BD
  `eventos`); solo el PDF va a S3, con la clave `evento{id}/ticket.pdf`. El POST genera el PDF en
  memoria (PDFBox) y lo sube; el PUT lo regenera; el DELETE lo borra. Si S3 falla, la operación
  MUST responder **502** y la transacción en BD MUST revertirse. No se usa disco ni EFS.
- Productor: si RabbitMQ no acepta la boleta, `POST /api/compras` MUST responder **502**.
- Consumidor: los resúmenes se guardan en la tabla `resumenes_compra` de la BD `compras` (mismo
  contenedor PostgreSQL, BD separada). Si el guardado falla, el mensaje MUST devolverse a la cola
  (no se pierde) y la respuesta es **502**.

**Razón**: el ticket descargable debe corresponder al evento registrado y ninguna boleta
publicada debe perderse.

### IV. Seguridad: Spring Security + IDaaS, sin secretos en el código

- Ambos microservicios MUST implementarse como **OAuth2 Resource Server** (Spring Security) que
  valida los JWT del IDaaS (Azure). API Gateway se ubica delante de ambos.
- MUST NOT incluirse credenciales en el código, en la imagen ni en el repositorio:
  - en la EC2, AWS se accede con el rol `LabInstanceProfile` (cadena de credenciales por
    defecto, IMDS con hop limit 2);
  - los secretos de despliegue (incluida la clave de RabbitMQ) viven en GitHub Secrets y en el
    `.env` de la EC2 (permisos 600). El usuario `guest` de RabbitMQ no se usa.

**Razón**: centralizar la identidad en el IDaaS y no exponer secretos es la práctica cloud que
el curso evalúa.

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

## Stack tecnológico y flujo de ejecución

**Stack aprobado** (cambiarlo requiere enmendar esta constitución):

| Capa | Tecnología |
|------|------------|
| Lenguaje | Java 21 |
| Framework | Spring Boot 4.1.x (webmvc, data-jpa, validation, amqp) |
| Seguridad | Spring Security (OAuth2 Resource Server, JWT del IDaaS) |
| Mensajería | RabbitMQ 4 (`rabbitmq:4-management`) con Spring AMQP |
| Build | Maven (wrapper `mvnw`, uno por microservicio) |
| Base de datos | PostgreSQL 16 vía Spring Data JPA / Hibernate (BD `eventos` y `compras`) |
| Almacenamiento | AWS SDK v2: S3 (solo productor) |
| PDF | Apache PDFBox 3.x (solo productor) |
| Infraestructura | Docker (multi-stage), Docker Compose, GitHub Actions, EC2 en AWS Academy Learner Lab (`us-east-1`) |
| Metodología | Spec-Driven Development con Spec Kit |

**Puntos de entrada**:

- `EventosApplication.main` (ms-productor, puerto 8080) y `ResumenesApplication.main`
  (ms-consumidor, puerto 8081).
- Contenedores: `java -jar app.jar`, con límite de heap por JVM.
- Despliegue: un push a `main` dispara `.github/workflows/deploy.yml`. El job `build-push`
  publica las imágenes `ms-productor` y `ms-consumidor` en Docker Hub; el job `deploy` entra a la
  EC2 por SSH, asegura un swap de 2 GB y ejecuta `compose pull`, `down -v` y `up -d`. La consola
  de RabbitMQ (15672) queda publicada, protegida por usuario y clave del secret.

**Flujo de mensajería**:

1. `POST /api/compras` (productor): valida el JWT y el body, busca el evento (404 si no
   existe), arma la boleta (evento, cantidad, precio unitario, total, fecha) y la publica en la
   cola `resumenes-compra`. Responde 202 con la boleta, o 502 si RabbitMQ falla.
2. `POST /api/resumenes/consumir` (consumidor): extrae una boleta, la guarda en
   `resumenes_compra` y confirma (ack). Responde 201, 204 si la cola está vacía o 502.

**Configuración**: solo mediante variables de entorno (`DB_URL`, `DB_USER`, `DB_PASSWORD`,
`S3_BUCKET`, `AWS_REGION`, `JWT_ISSUER_URI`, `JWT_AUDIENCE`, `RABBITMQ_HOST`, `RABBITMQ_PORT`,
`RABBITMQ_USER`, `RABBITMQ_PASSWORD`).

## Flujo de trabajo y calidad

- **Ramas**:
  - `main` es la rama principal y la única que despliega;
  - las features nuevas se desarrollan, prueban y validan en `development`;
  - después se fusionan en `main`;
  - MUST NOT hacerse merge a `main` sin la validación previa en `development`;
  - `Exp2` queda como referencia histórica y ya no despliega.
- **SDD**: cada feature sigue `specify → (clarify) → plan → tasks → implement`, y MUST
  verificarse contra esta constitución en el plan.
- **Pruebas**: cada microservicio mantiene sus pruebas de seguridad (`./mvnw test`), que corren
  sin Azure, BD, S3 ni RabbitMQ.
- **Documentación**: `README.md`, `CLAUDE.md` y las colecciones Postman MUST actualizarse con
  cada cambio de endpoints.
- **Deuda técnica conocida**: se registra como sugerencias. Solo se aborda si el usuario la
  aprueba como feature.
  - Borrar o sobrescribir en S3 antes del commit puede dejar BD y S3 inconsistentes si el commit
    falla.
  - Si el ack al broker falla después de guardar, la boleta puede volver a consumirse (el
    `codigoBoleta` único evita el duplicado en BD pero la petición responde error).
  - Las fuentes Standard14 de PDFBox fallan con caracteres fuera de WinAnsi y la API responde 500.
  - La entidad JPA `Evento` se usa como DTO.
  - Las respuestas 502 exponen el mensaje interno del SDK.
  - Se usa `ddl-auto=update` sin migraciones.
  - Los contenedores corren como root.
  - Los listados no tienen paginación.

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

**Version**: 2.0.0 | **Ratified**: 2026-11-29 | **Last Amended**: 2026-12-07
