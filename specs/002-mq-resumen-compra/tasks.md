# Tasks: Resumen de compra por cola de mensajes (productor / consumidor)

**Input**: `specs/002-mq-resumen-compra/` (plan, spec, research, data-model, contracts, quickstart)
**Tests**: solo pruebas de seguridad (patrón de la feature 001), sin TDD.

## Phase 1: Setup

- [x] T001 Mover el servicio actual a `ms-productor/` con `git mv` (`src/`, `pom.xml`, `Dockerfile`, `mvnw`, `mvnw.cmd`, `.mvn/`, `.dockerignore`) y comprobar `cd ms-productor && ./mvnw test`
- [x] T002 Crear el esqueleto de `ms-consumidor/` (copiar `mvnw`, `mvnw.cmd`, `.mvn/`, `Dockerfile`, `.dockerignore`) y `ms-consumidor/pom.xml` (artifactId `resumenes`, Boot 4.1.2: webmvc, data-jpa, validation, oauth2-resource-server, amqp, postgresql + starters de test)
- [x] T003 [P] Agregar `spring-boot-starter-amqp` a `ms-productor/pom.xml`

## Phase 2: Foundational

- [x] T004 [P] `ms-productor/src/main/java/cl/duoc/eventos/config/RabbitMQConfig.java`: constantes `COLA="resumenes-compra"`, `EXCHANGE="compras.exchange"`, `ROUTING_KEY="compra.resumen"`; beans Queue durable, DirectExchange, Binding, `JacksonJsonMessageConverter`
- [x] T005 [P] Propiedades `spring.rabbitmq.*` desde `RABBITMQ_HOST`/`RABBITMQ_PORT`/`RABBITMQ_USER`/`RABBITMQ_PASSWORD` en `ms-productor/src/main/resources/application.properties`
- [x] T006 [P] `ms-consumidor/src/main/java/cl/duoc/resumenes/ResumenesApplication.java` y `ms-consumidor/src/main/resources/application.properties` (puerto 8081, `DB_URL` default `jdbc:postgresql://localhost:5432/compras`, RabbitMQ, JWT)
- [x] T007 [P] `ms-consumidor/src/main/java/cl/duoc/resumenes/config/SecurityConfig.java` (copia del productor) y `config/RabbitMQConfig.java` (misma topología + conversor)
- [x] T008 `initdb/01-compras.sql` (`CREATE DATABASE compras;`) y `docker-compose.yml`: servicios `db` (monta initdb), `rabbitmq` (`rabbitmq:4-management`, user/pass de `.env`, 15672 publicado, `mem_limit: 256m`, healthcheck), `productor` (`build: ./ms-productor`, imagen `ms-productor`, 8080) y `consumidor` (`build: ./ms-consumidor`, imagen `ms-consumidor`, 8081), `JAVA_TOOL_OPTIONS=-Xmx256m -XX:MaxMetaspaceSize=128m`, `depends_on` con `service_healthy`

## Phase 3: User Story 1 — Comprar y publicar la boleta (P1) 🎯 MVP

**Independent Test**: `POST /api/compras` → 202 y 1 mensaje en `resumenes-compra`.

- [x] T009 [P] [US1] `ms-productor/src/main/java/cl/duoc/eventos/dto/CompraRequest.java` (record: `@NotNull Long eventoId`, `@Min(1) int cantidad`)
- [x] T010 [P] [US1] `ms-productor/src/main/java/cl/duoc/eventos/dto/ResumenCompra.java` (record: codigoBoleta, eventoId, evento, fechaEvento, cantidad, precioUnitario, precioTotal, fechaCompra)
- [x] T011 [US1] `ms-productor/src/main/java/cl/duoc/eventos/service/CompraService.java`: evento o 404; total = precio × cantidad; UUID; `convertAndSend(EXCHANGE, ROUTING_KEY, boleta)`; `AmqpException` → 502
- [x] T012 [US1] `ms-productor/src/main/java/cl/duoc/eventos/controller/CompraController.java`: `POST /api/compras` `@Valid` → 202

## Phase 4: User Story 2 — Consumir y registrar (P1)

**Independent Test**: con 1 boleta en cola, `POST /api/resumenes/consumir` → 201; de nuevo → 204.

- [x] T013 [P] [US2] `ms-consumidor/src/main/java/cl/duoc/resumenes/dto/BoletaMensaje.java` (record con los campos de la boleta)
- [x] T014 [P] [US2] `ms-consumidor/src/main/java/cl/duoc/resumenes/model/ResumenCompra.java` (tabla `resumenes_compra`; `codigo_boleta` NOT NULL UNIQUE; demás columnas NOT NULL; `fecha_registro`) y `repository/ResumenCompraRepository.java` (`findByCodigoBoleta`)
- [x] T015 [US2] `ms-consumidor/src/main/java/cl/duoc/resumenes/service/ResumenCompraService.java`: `basicGet(COLA,false)`; vacío → empty; JSON inválido → nack sin requeue + 502; código existente → ack + existente (200); guardar `saveAndFlush` → ack (201); error al guardar → nack requeue + 502; error AMQP → 502
- [x] T016 [US2] `ms-consumidor/src/main/java/cl/duoc/resumenes/controller/ResumenCompraController.java`: `POST /api/resumenes/consumir` → 201/200/204

## Phase 5: User Story 3 — Consultar resúmenes (P2)

- [x] T017 [US3] `listar()` y `obtener(id)` (404) en `ResumenCompraService` y `GET /api/resumenes`, `GET /api/resumenes/{id}` en `ResumenCompraController`

## Phase 6: User Story 4 — Acceso protegido (P1)

- [x] T018 [P] [US4] Incluir `CompraController` en los tests de `ms-productor/src/test/java/cl/duoc/eventos/security/` (401 sin token, 202 con token, mock de `CompraService`)
- [x] T019 [P] [US4] `ms-consumidor/src/test/java/cl/duoc/resumenes/security/`: `JwtTestSupport`, `AccesoSinTokenTest`, `TokenValidoTest` sobre `/api/resumenes`
- [x] T020 [US4] `./mvnw test` en ambos servicios en verde

## Phase 7: Polish & despliegue

- [x] T021 `.github/workflows/deploy.yml`: matrix de 2 imágenes, scp de `docker-compose.yml` + `initdb/`, swap 2 GB, `.env` con `RABBITMQ_USER`/`RABBITMQ_PASSWORD`, pull de ambos servicios
- [x] T022 [P] `README.md` y `CLAUDE.md` (arquitectura, endpoints, variables, despliegue, tareas manuales en AWS)
- [x] T023 [P] `postman_collection.json` y `postman_collection_Exp2.json`: compra, consumir, listar, obtener, cola vacía (variables `baseUrl` y `baseUrlConsumidor`)
- [x] T024 Validación local según `quickstart.md` (docker compose)
- [x] T025 Commit/push a `development`; validación en EC2 tras merge a `main` (lo autoriza el usuario)

## Dependencies

Setup → Foundational → US1 → US2 (necesita boletas de US1 para la prueba manual) → US3 → US4 → Polish.
US1 y US2 pueden programarse en paralelo (servicios distintos).

## Parallel examples

- T003, T004, T005 (productor) junto con T006, T007 (consumidor).
- T009/T010 y T013/T014.
- T018 y T019; T022 y T023.

## Implementation Strategy

MVP = US1 (boleta en la cola visible en la consola). Luego US2+US3 (consumidor), US4 (tests), despliegue.

## Validación en EC2 (T025, 2026-12-08)

- Instancia t3.large, 20 GiB: deploy OK (4 contenedores, `db` y `rabbitmq` healthy; 6,3 GB de 19 GB en disco).
- `postman_collection_Exp2.json` por el API Gateway: 23 requests, 39 aserciones, 0 fallos (CRUD + PDF en S3, compra 202,
  400/404/401, consumo 201, cola vacía 204, listar/obtener/404).
- Directo a la EC2: cola sube a 2 tras 2 compras y baja al consumir; consola 15672 rechaza sin credenciales y `guest` (401);
  5672 cerrado desde internet.
- Memoria tras la prueba: productor ~308 MiB, consumidor ~268 MiB, PostgreSQL ~61 MiB, RabbitMQ ~114/256 MiB; swap sin uso.
