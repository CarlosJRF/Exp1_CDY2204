# Tasks: Generación de tickets por cola con cola de errores (DLQ)

**Input**: `specs/003-tickets-cola-dlq/` (plan, spec, research, data-model, contracts, quickstart)
**Tests**: solo se ajustan las pruebas de seguridad existentes (patrón de la feature 001), sin TDD.

## Phase 1: Setup

- [X] T001 [P] Quitar la dependencia `pdfbox` de `ms-productor/pom.xml` (la generación del PDF se mueve al consumidor)
- [X] T002 [P] Agregar a `ms-consumidor/pom.xml` el BOM `software.amazon.awssdk:bom:2.57.11` (dependencyManagement), `software.amazon.awssdk:s3` y `org.apache.pdfbox:pdfbox:3.0.8` (igual que el productor)

## Phase 2: Foundational (topología, BD única, entidades compartidas)

- [X] T003 [P] `ms-productor/src/main/java/cl/duoc/eventos/config/RabbitMQConfig.java`: constantes `EXCHANGE_TICKETS="eventos.exchange"`, `COLA_TICKETS="tickets-evento"`, `ROUTING_KEY_TICKETS="evento.ticket"`, `DLX="dlx.exchange"`, `DLQ_TICKETS="tickets-evento.dlq"`, `DLQ_RESUMENES="resumenes-compra.dlq"`; las colas `tickets-evento` y `resumenes-compra` se declaran con `QueueBuilder.durable(..).deadLetterExchange(DLX).deadLetterRoutingKey(<cola>.dlq)`; beans `DirectExchange` para `eventos.exchange` y `dlx.exchange`, DLQ durables y sus bindings (routing key = nombre de la DLQ) según `contracts/topologia-colas.md`; se mantiene el `JacksonJsonMessageConverter`
- [X] T004 [P] `ms-consumidor/src/main/java/cl/duoc/resumenes/config/RabbitMQConfig.java`: exactamente la misma topología y los mismos argumentos que T003 (si no coinciden, PRECONDITION_FAILED), sin conversor
- [X] T005 [P] `ms-consumidor/src/main/java/cl/duoc/resumenes/model/Evento.java` (copia de la entidad del productor: tabla `eventos`, id `IDENTITY`, `nombre` `@NotBlank`, `fecha` `@NotNull`, `precio` `@NotNull @PositiveOrZero`) y `repository/EventoRepository.java` (`JpaRepository<Evento, Long>`)
- [X] T006 [P] `ms-consumidor/src/main/java/cl/duoc/resumenes/config/S3Config.java` (copia de `ms-productor/.../config/S3Config.java`: región desde `app.aws.region`, cadena de credenciales por defecto)
- [X] T007 `ms-consumidor/src/main/resources/application.properties`: `DB_URL` default `jdbc:postgresql://localhost:5432/eventos`; `app.s3.bucket=${S3_BUCKET:}`, `app.aws.region=${AWS_REGION:us-east-1}`; `spring.rabbitmq.listener.simple.acknowledge-mode=auto`, `spring.rabbitmq.listener.simple.default-requeue-rejected=false`, `spring.rabbitmq.listener.simple.prefetch=1`
- [X] T008 `docker-compose.yml`: consumidor con `DB_URL: jdbc:postgresql://db:5432/eventos`, `S3_BUCKET`, `AWS_REGION` y `AWS_ACCESS_KEY_ID`/`AWS_SECRET_ACCESS_KEY`/`AWS_SESSION_TOKEN` opcionales (igual que el productor); quitar el volumen `./initdb` del servicio `db` y actualizar los comentarios (colas principales + DLQ)
- [X] T009 Eliminar `initdb/` (`git rm -r initdb`) y en `.github/workflows/deploy.yml` copiar solo `docker-compose.yml` (paso scp: `source: docker-compose.yml`, renombrar el paso)
- [X] T010 [P] `dto/SolicitudTicket.java` en ambos servicios (`ms-productor/src/main/java/cl/duoc/eventos/dto/` y `ms-consumidor/src/main/java/cl/duoc/resumenes/dto/`): record `(String operacion, Long eventoId, String nombre, LocalDate fecha, BigDecimal precio, LocalDateTime solicitadoEn)`; en el consumidor, método `error()` que devuelve el motivo o `null`: operación distinta de `"CREAR"`/`"ACTUALIZAR"`, `nombre` vacío, `fecha` nula, `precio` nulo o `< 0`, `eventoId` nulo en ACTUALIZAR (ver `data-model.md`)

**Checkpoint**: ambos servicios compilan (`./mvnw -q compile`).

## Phase 3: User Story 1 — Crear evento por la cola (P1) 🎯 MVP

**Independent Test**: `POST /api/eventos` → 202; en segundos el evento aparece en `GET /api/eventos` y su PDF se descarga.

- [X] T011 [US1] `ms-productor/src/main/java/cl/duoc/eventos/service/EventoService.java`: inyectar `RabbitTemplate`; `crear(Evento)` arma `SolicitudTicket("CREAR", null, nombre, fecha, precio, LocalDateTime.now())` y la publica con un método privado `publicar` (`convertAndSend(EXCHANGE_TICKETS, ROUTING_KEY_TICKETS, solicitud)`; `AmqpException` → `ResponseStatusException` 502); quitar `@Transactional` y la escritura en BD/S3 de `crear`; log INFO `[TICKETS] Solicitud CREAR publicada: nombre=…`
- [X] T012 [US1] `ms-productor/src/main/java/cl/duoc/eventos/service/TicketPdfService.java`: eliminar `subir` y `generarPdf` (y los imports de PDFBox); quedan `clave`, `descargar`, `borrar`
- [X] T013 [US1] `ms-productor/src/main/java/cl/duoc/eventos/controller/EventoController.java`: `POST` devuelve `ResponseEntity<SolicitudTicket>` con **202**; actualizar el Javadoc
- [X] T014 [US1] `ms-consumidor/src/main/java/cl/duoc/resumenes/service/TicketService.java` (NUEVO, `@Transactional procesar(SolicitudTicket)`): CREAR → `saveAndFlush` de un `Evento` nuevo; luego genera el PDF en memoria (mover `generarPdf` desde el productor, mismo contenido) y `s3.putObject` en `evento{id}/ticket.pdf` (`application/pdf`); bucket vacío → excepción; logs INFO `Evento guardado id=…`, `PDF generado (… bytes)`, `Subido a S3 clave=…`
- [X] T015 [US1] `ms-consumidor/src/main/java/cl/duoc/resumenes/listener/TicketListener.java` (NUEVO): `@RabbitListener(queues = RabbitMQConfig.COLA_TICKETS)` recibe `Message`; log `[TICKETS] Recibida: <body>`; convierte con el `JsonMapper` a `SolicitudTicket`; si `error()` ≠ null lanza; delega en `TicketService.procesar`; log `OK (ack)`; `catch (Exception e)` → log WARN `[TICKETS] RECHAZADO → DLQ: <motivo>` y `throw new AmqpRejectAndDontRequeueException(...)`

**Checkpoint**: US1 funciona en local (quickstart §3.1–3.2).

## Phase 4: User Story 2 — Actualizar evento por la cola (P1)

**Independent Test**: `PUT /api/eventos/{id}` → 202 y el evento/PDF muestran los nuevos datos; id inexistente → 404.

- [X] T016 [US2] `ms-productor/.../service/EventoService.java`: `actualizar(id, datos)` → `buscar(id)` (404) y publica `SolicitudTicket("ACTUALIZAR", id, …)`; sin `@Transactional`; log `[TICKETS] Solicitud ACTUALIZAR publicada: id=…`. `eliminar` y `descargarTicket` sin cambios
- [X] T017 [US2] `ms-productor/.../controller/EventoController.java`: `PUT` devuelve `ResponseEntity<SolicitudTicket>` con **202**
- [X] T018 [US2] `ms-consumidor/.../service/TicketService.java`: ACTUALIZAR → `findById(eventoId)` (si no existe: excepción "Evento id=… no existe"), actualiza nombre/fecha/precio, `saveAndFlush`, regenera y sobrescribe el PDF

## Phase 5: User Story 3 — Errores a la DLQ (P1)

**Independent Test**: cada mensaje inválido de `contracts/mensaje-solicitud-ticket.md` suma 1 en `tickets-evento.dlq` con `x-death`, sin evento nuevo; boleta inválida → `resumenes-compra.dlq`.

- [X] T019 [US3] Verificar que en `TicketService` el PDF y la subida a S3 ocurren DESPUÉS de `saveAndFlush` y dentro de la transacción, para que un fallo del PDF (emoji) o de S3 revierta el evento (FR-009/SC-003)
- [X] T020 [US3] `ms-consumidor/.../service/ResumenCompraService.java`: actualizar el comentario del `basicNack(tag, false, false)` (la boleta inválida va a `resumenes-compra.dlq`) y el mensaje 502 ("se envió a la DLQ"); logs `[RESUMENES] Boleta … registrada`, `ya registrada`, `inválida → DLQ`, `error de BD → vuelve a la cola`
- [X] T021 [US3] `postman_collection_RabbitMQ.json`: carpeta "Simulación de errores → DLQ" con requests a la API de gestión (`POST /api/exchanges/%2F/eventos.exchange/publish`, routing key `evento.ticket`) para los 5 cuerpos inválidos del contrato, cada uno con test (`routed: true`); request `POST /api/queues/%2F/tickets-evento.dlq/get` (`ackmode: ack_requeue_true`, `count: 10`) con tests sobre `x-death` (`reason=rejected`, `queue=tickets-evento`); caso 6: publicar boleta inválida en `compras.exchange` + request a `{{baseUrlConsumidor}}/api/resumenes/consumir` (espera 502) + lectura de `resumenes-compra.dlq`; actualizar la carpeta de topología para verificar las 4 colas, `dlx.exchange` y los argumentos `x-dead-letter-*`

## Phase 6: User Story 4 — Logs por paso (P2)

**Independent Test**: con `docker compose logs -f productor consumidor`, cada paso aparece en orden.

- [X] T022 [P] [US4] `ms-productor/.../service/CompraService.java`: log `[COMPRAS] Boleta <codigo> publicada (evento=…, total=…)`; `TicketPdfService.borrar`: log `[TICKETS] PDF borrado de S3 clave=…`; `EventoService.eliminar`: log `[TICKETS] Evento id=… eliminado`
- [X] T023 [US4] Revisar que todos los logs de T011–T020 usen `LoggerFactory.getLogger(<Clase>.class)`, INFO para pasos y WARN para rechazos, con los prefijos `[TICKETS]`, `[COMPRAS]`, `[RESUMENES]`

## Phase 7: User Story 5 — Seguridad sin cambios (P1)

**Independent Test**: `./mvnw test` en ambos servicios.

- [X] T024 [US5] `ms-productor/src/test/java/cl/duoc/eventos/security/TokenValidoTest.java` (y `AccesoSinTokenTest`/`TokenAjenoTest` si mockean `crear`/`actualizar`): los mocks de `crear`/`actualizar` devuelven `SolicitudTicket` y esperan **202**; el caso 502 de crear se mantiene (error de RabbitMQ)
- [X] T025 [US5] Ejecutar `(cd ms-productor && ./mvnw test)` y `(cd ms-consumidor && ./mvnw test)`; confirmar que `@WebMvcTest` no carga `TicketListener` ni requiere S3/BD/RabbitMQ

## Phase 8: Polish & documentación

- [X] T026 [P] `postman_collection.json`: POST/PUT de eventos esperan 202 (y body con `operacion`); descripciones actualizadas
- [X] T027 [P] `postman_collection_Exp2.json`: crear/actualizar esperan 202; tras crear, esperar y buscar el evento por su nombre único en `GET /api/eventos` (reintento acotado con `setNextRequest`, máximo ~10 intentos) para guardar el `eventoId`; tras actualizar, esperar a que GET refleje los cambios antes de descargar el PDF
- [X] T028 [P] `README.md`: arquitectura (tickets por cola, listener, DLQ, BD única), tabla de endpoints (202), topología, logs, simulación de errores, sin BD `compras`
- [X] T029 [P] `CLAUDE.md`: alinear con la constitución 3.0.0 (alcance sin "listeners automáticos", decisiones, endpoints, código de ambos servicios, variables del consumidor, despliegue sin initdb, colección RabbitMQ con DLQ)
- [X] T030 Validación local completa según `quickstart.md` (§2–§5), incluido el caso de `S3_BUCKET` vacío
  - Hecho (2026-12-13, stack aislado sin S3 ni token): topología (4 colas, DLX, bindings), listener conectado, los 5 mensajes inválidos + 1 válido sin bucket → `tickets-evento.dlq` con `x-death` (`rejected`, `tickets-evento`), 0 eventos en BD (rollback), logs por paso.
  - Flujo feliz con token de Azure y S3, caso 6 de boletas y colecciones Postman completas: validados en la EC2 (ver T031).
- [X] T031 Commit y push a `development`; tras la validación, merge a `main` y validación en la EC2 por API Gateway (quickstart §6) con los logs por SSH
  - Hecho (2026-12-14): merge `ac8fea6` desplegado; `postman_collection_Exp2.json` y `postman_collection_RabbitMQ.json` (carpetas 6 y 7) pasan sin fallos contra la EC2.
- [X] T032 [P] `Guia_Exp3_CDY2204.odt` (local, ignorada): sección de tickets por cola, DLQ, errores simulados y lectura de logs

## Phase 9: Refinamiento — demora visible del listener (2026-12-14)

- [X] T033 `ms-consumidor/.../listener/TicketListener.java`: esperar `app.tickets.demora-ms` (`TICKETS_DEMORA_MS`, default 5000) antes de procesar, fuera de la transacción, con log `[TICKETS] Procesando en N s`; `InterruptedException` restaura el flag y rechaza a la DLQ
- [X] T034 `postman_collection_RabbitMQ.json`: carpeta "6 Acumulación en la cola" (3 solicitudes seguidas, Ready/Unacked, espera hasta 0, eventos registrados); errores → 7 (7.7 con reintentos hasta 5 mensajes), limpieza → 8; esperas de las 3 colecciones hasta 15 intentos
- [X] T035 `README.md`, `CLAUDE.md`, `research.md` (R4) con la demora

## Dependencies & Execution Order

- Phase 1 → Phase 2 → US1 → US2 → US3 → US4 → US5 → Polish.
- US2 y US3 dependen de `TicketService`/`TicketListener` de US1. US4 depende del código de US1–US3. US5 (tests) después de cambiar el controller (T013/T017).
- T008/T009 (compose/workflow) son independientes del código Java.

## Parallel Opportunities

- Phase 1: T001 ∥ T002.
- Phase 2: T003 ∥ T004 ∥ T005 ∥ T006 ∥ T010; luego T007, T008, T009.
- US1: T011–T013 (productor) ∥ T014–T015 (consumidor).
- Polish: T026 ∥ T027 ∥ T028 ∥ T029 ∥ T032.

## Implementation Strategy

1. **MVP**: Phases 1–3 (crear evento por la cola, listener, PDF en S3) + T024/T025 para mantener los tests en verde.
2. Agregar US2 (PUT) y US3 (DLQ demostrable con Postman).
3. Logs (US4), documentación y colecciones; validación local → `development` → `main` → EC2.
