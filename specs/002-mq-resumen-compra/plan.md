# Implementation Plan: Resumen de compra por cola de mensajes (productor / consumidor)

**Branch**: `development` | **Date**: 2026-12-07 | **Spec**: [spec.md](spec.md)
**Input**: Feature specification from `specs/002-mq-resumen-compra/spec.md`

## Summary

Se separa el sistema en dos microservicios Spring Boot que se comunican por RabbitMQ. **ms-productor** (el
servicio actual de eventos, movido a `ms-productor/`) agrega `POST /api/compras`, que calcula la boleta y la
publica en la cola `resumenes-compra` (202). **ms-consumidor** (nuevo, `ms-consumidor/`, puerto 8081) expone
`POST /api/resumenes/consumir`, que extrae una boleta con `basicGet` + ack manual y la guarda en la tabla
`resumenes_compra` de la BD `compras`, más `GET /api/resumenes[/{id}]`. Compose agrega RabbitMQ 4 con consola;
el workflow construye dos imágenes y amplía el swap a 2 GB.

## Technical Context

**Language/Version**: Java 21
**Primary Dependencies**: Spring Boot 4.1.2 (webmvc, data-jpa, validation, oauth2-resource-server, amqp);
Spring AMQP 4.1.2 (`JacksonJsonMessageConverter`); AWS SDK v2 S3 y PDFBox 3 (solo productor)
**Storage**: PostgreSQL 16, BD `eventos` (productor) y `compras` (consumidor) en el mismo contenedor; S3 (PDF)
**Messaging**: RabbitMQ 4 (`rabbitmq:4-management`): exchange directo `compras.exchange`, routing key
`compra.resumen`, cola durable `resumenes-compra`
**Testing**: JUnit 5 + `@WebMvcTest` con JWKS local (patrón de la feature 001), `./mvnw test` por servicio
**Target Platform**: Docker Compose en EC2 Ubuntu 26.04 (~1 GB RAM + swap 2 GB)
**Project Type**: dos web services (microservicios) en un repositorio
**Performance Goals**: uso académico; sin metas de carga
**Constraints**: memoria: `-Xmx256m` por JVM, RabbitMQ `mem_limit 256m`; sin credenciales en el repo
**Scale/Scope**: 4 endpoints nuevos, 2 servicios, 1 broker

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principio (v2.0.0) | Cumplimiento |
|--------------------|--------------|
| I. Alcance | Solo los endpoints listados en la constitución; sin extras. ✅ |
| II. Dos microservicios en capas | `ms-productor` (`cl.duoc.eventos`) y `ms-consumidor` (`cl.duoc.resumenes`); `CompraService` y `ResumenCompraService` son los únicos que tocan RabbitMQ; sin Lombok; constructor injection; `ResponseStatusException`. ✅ |
| III. Consistencia | Productor no persiste compras; 502 si el broker falla. Consumidor: ack solo tras guardar, nack+requeue si falla. ✅ |
| IV. Seguridad | Ambos como Resource Server; clave RabbitMQ en secret/.env; sin `guest`. ✅ |
| V. Comportamiento | Decisiones tomadas con el usuario antes del plan. ✅ |

Re-check post-diseño: sin cambios, sin violaciones.

## Project Structure

### Documentation (this feature)

```text
specs/002-mq-resumen-compra/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── api-productor-compras.md
│   ├── api-consumidor-resumenes.md
│   └── mensaje-boleta.md
└── tasks.md            # /speckit-tasks
```

### Source Code (repository root)

```text
docker-compose.yml               # db + rabbitmq + productor + consumidor
initdb/01-compras.sql            # CREATE DATABASE compras
.github/workflows/deploy.yml     # matrix de 2 imágenes, swap 2 GB
ms-productor/                    # (git mv del servicio actual)
├── pom.xml  Dockerfile  mvnw  .mvn/
└── src/main/java/cl/duoc/eventos/
    ├── config/  S3Config, SecurityConfig, RabbitMQConfig (nuevo)
    ├── controller/  EventoController, CompraController (nuevo)
    ├── dto/  CompraRequest, ResumenCompra (nuevos)
    ├── service/  EventoService, TicketPdfService, CompraService (nuevo)
    ├── model/  repository/
    (test: security/* existentes + CompraController en el slice)
ms-consumidor/                   # nuevo
├── pom.xml  Dockerfile  mvnw  .mvn/
└── src/main/java/cl/duoc/resumenes/
    ├── ResumenesApplication
    ├── config/  SecurityConfig, RabbitMQConfig
    ├── controller/  ResumenCompraController
    ├── dto/  BoletaMensaje
    ├── model/  ResumenCompra
    ├── repository/  ResumenCompraRepository
    └── service/  ResumenCompraService
    (test: security/JwtTestSupport, AccesoSinTokenTest, TokenValidoTest)
```

**Structure Decision**: dos carpetas hermanas con proyectos Maven independientes; infraestructura y
documentación compartidas en la raíz.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| DTO de boleta duplicado en ambos servicios | Cada microservicio es independiente (sin librería compartida) | Un módulo común acopla builds e imágenes |
