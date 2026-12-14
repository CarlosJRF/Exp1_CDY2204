# Implementation Plan: Generación de tickets por cola con cola de errores (DLQ)

**Branch**: `development` | **Date**: 2026-12-13 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/003-tickets-cola-dlq/spec.md`

## Summary

POST y PUT de `/api/eventos` dejan de escribir en BD/S3: el productor valida y publica una `SolicitudTicket` en
la cola `tickets-evento` (202). En `ms-consumidor`, un `@RabbitListener` la procesa en una transacción (BD →
PDF con PDFBox → S3). Cualquier error rechaza el mensaje sin requeue y el broker lo deriva por `dlx.exchange` a
`tickets-evento.dlq`. La cola `resumenes-compra` gana su propia DLQ. Ambos servicios comparten la BD `eventos`.
Se agregan logs SLF4J por paso y una carpeta de errores simulados en la colección de RabbitMQ.

## Technical Context

**Language/Version**: Java 21

**Primary Dependencies**: Spring Boot 4.1.2 (webmvc, data-jpa, validation, amqp, oauth2-resource-server),
Spring AMQP 4, AWS SDK v2 S3 (bom 2.57.11, ahora también en el consumidor), PDFBox 3.0.8 (se mueve al consumidor)

**Storage**: PostgreSQL 16, una BD `eventos` (tablas `eventos`, `resumenes_compra`); S3 para los PDF

**Testing**: JUnit 5 + `@WebMvcTest` con JWKS local (`./mvnw test`, sin Azure/BD/S3/RabbitMQ)

**Target Platform**: Linux (Docker Compose en EC2 t3.large, Ubuntu 26.04)

**Project Type**: dos microservicios web (REST + mensajería)

**Performance Goals**: solicitud válida procesada (evento + PDF en S3) en < 10 s (SC-001)

**Constraints**: `-Xmx256m` por JVM, RabbitMQ `mem_limit: 256m`; sin reintentos; sin endpoints nuevos

**Scale/Scope**: demo académica, decenas de mensajes

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.* — Constitución 3.0.0.

| Principio | Verificación | Estado |
|-----------|--------------|--------|
| I. Alcance | Sin endpoints nuevos; POST/PUT → 202 + cola; listener automático de tickets; resto igual | ✅ |
| II. Capas | Productor: `EventoService` (único publicador de tickets), `CompraService` (boletas), `TicketPdfService` (solo descarga/borra S3). Consumidor: `TicketListener` → `TicketService` (BD+PDF+S3) y `ResumenCompraService` (basicGet). Sin HTTP entre servicios. Constructor, `ResponseStatusException`, sin Lombok | ✅ |
| III. Datos | Una BD `eventos`; transacción en el consumidor con rollback + reject → DLQ; DELETE con 502 + rollback; 502 si RabbitMQ no acepta | ✅ |
| IV. Seguridad | Sin cambios en `SecurityConfig`; el consumidor usa el rol de la instancia para S3; sin llaves en código | ✅ |
| V. Asistente | Decisiones tomadas con el usuario en el plan aprobado | ✅ |
| VI. Trazabilidad | DLX/DLQ declaradas en ambos `RabbitMQConfig`; sin código que publique/consuma en DLQ; errores simulados solo por Postman; logs por paso | ✅ |

Post-diseño (Phase 1): sin violaciones; no hay Complexity Tracking.

## Project Structure

### Documentation (this feature)

```text
specs/003-tickets-cola-dlq/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── api-productor-eventos.md
│   ├── mensaje-solicitud-ticket.md
│   └── topologia-colas.md
├── checklists/requirements.md
└── tasks.md             # /speckit-tasks
```

### Source Code (repository root)

```text
ms-productor/
├── pom.xml                                   # quitar PDFBox
└── src/main/java/cl/duoc/eventos/
    ├── config/RabbitMQConfig.java            # + eventos.exchange, tickets-evento, dlx.exchange, DLQs; DLX en resumenes-compra
    ├── dto/SolicitudTicket.java              # NUEVO record
    ├── service/EventoService.java            # crear/actualizar publican (RabbitTemplate) + logs
    ├── service/TicketPdfService.java         # solo descargar/borrar + logs
    ├── service/CompraService.java            # + log
    └── controller/EventoController.java      # POST/PUT → 202 con SolicitudTicket
    src/test/.../security/TokenValidoTest.java  # POST/PUT esperan 202

ms-consumidor/
├── pom.xml                                   # + S3 (bom) + PDFBox
└── src/main/
    ├── java/cl/duoc/resumenes/
    │   ├── config/RabbitMQConfig.java        # misma topología que el productor
    │   ├── config/S3Config.java              # NUEVO (copia del productor)
    │   ├── dto/SolicitudTicket.java          # NUEVO record + error()
    │   ├── model/Evento.java                 # NUEVO (copia, tabla eventos)
    │   ├── repository/EventoRepository.java  # NUEVO
    │   ├── listener/TicketListener.java      # NUEVO @RabbitListener → reject a DLQ
    │   ├── service/TicketService.java        # NUEVO @Transactional BD + PDF + S3 + logs
    │   └── service/ResumenCompraService.java # + logs (nack inválido → DLQ)
    └── resources/application.properties      # DB eventos, S3, listener (auto, sin requeue, prefetch 1)

docker-compose.yml                            # consumidor: DB eventos, S3_BUCKET, AWS_*; quitar ./initdb
initdb/                                       # ELIMINAR
.github/workflows/deploy.yml                  # scp solo docker-compose.yml
postman_collection.json, postman_collection_Exp2.json, postman_collection_RabbitMQ.json
README.md, CLAUDE.md
```

**Structure Decision**: se mantienen los dos microservicios existentes; el consumidor de tickets se agrega a
`ms-consumidor` en un paquete `listener/` (punto de entrada por cola, equivalente a `controller/`).

## Diseño clave

1. **Topología** (`contracts/topologia-colas.md`): `QueueBuilder.durable(COLA).deadLetterExchange(DLX)
   .deadLetterRoutingKey(COLA + ".dlq")` en ambas colas principales; `DirectExchange dlx.exchange`; dos DLQ
   durables con sus bindings. Constantes con los mismos nombres en ambos `RabbitMQConfig`.
2. **Productor**: `EventoService.crear(evento)` → `publicar(new SolicitudTicket("CREAR", null, ...))`;
   `actualizar(id, datos)` → `buscar(id)` (404) → publicar `ACTUALIZAR`. `publicar` atrapa `AmqpException` → 502.
   Sin `@Transactional` en crear/actualizar (ya no tocan BD).
3. **Consumidor**: `TicketListener.recibir(Message)`: log recibido → `json.readValue` → `error()` → 
   `tickets.procesar(solicitud)`; `catch (Exception e)` → log WARN `RECHAZADO → DLQ: motivo` →
   `throw new AmqpRejectAndDontRequeueException(...)`. `TicketService.procesar` (`@Transactional`):
   CREAR → `saveAndFlush`; ACTUALIZAR → `findById` (si no existe, excepción) → set + `saveAndFlush`; luego
   `generarPdf` (movido desde el `TicketPdfService` del productor) y `s3.putObject` en `evento{id}/ticket.pdf`.
   Bucket vacío → excepción.
4. **Properties del consumidor**: `spring.rabbitmq.listener.simple.acknowledge-mode=auto`,
   `default-requeue-rejected=false`, `prefetch=1`; `app.s3.bucket=${S3_BUCKET:}`, `app.aws.region=${AWS_REGION:us-east-1}`.
5. **Logs** (R9): productor `[TICKETS] Solicitud CREAR publicada: nombre=…`, `[COMPRAS] Boleta … publicada`,
   `[TICKETS] PDF borrado de S3 …`; consumidor `[TICKETS] Recibida …`, `Evento guardado id=…`, `PDF generado (… bytes)`,
   `Subido a S3 …`, `OK (ack)`, `RECHAZADO → DLQ: …`; `[RESUMENES] Boleta … registrada` / `inválida → DLQ`.

## Complexity Tracking

Sin violaciones que justificar.
