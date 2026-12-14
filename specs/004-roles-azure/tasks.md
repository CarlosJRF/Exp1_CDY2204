# Tasks: Autorización por roles con Azure (feature 004)

**Input**: [spec.md](spec.md), [plan.md](plan.md), [quickstart.md](quickstart.md). Constitución 3.1.0.

## Phase 1: Gobernanza
- [X] T001 Enmendar la constitución a 3.1.0 (principio IV: roles, 403, el gateway solo autentica) en `.specify/memory/constitution.md`
- [X] T002 Anotar en `specs/001-jwt-resource-server/spec.md` que FR-009 queda reemplazado por la feature 004

## Phase 2: Código (US1, US2, US3)
- [X] T003 [P] [US1] Reglas por rol y constantes `ROL_GESTOR`/`ROL_DESCARGA` en `ms-productor/src/main/java/cl/duoc/eventos/config/SecurityConfig.java`
- [X] T004 [P] [US2] Todas las rutas con `Eventos.Gestionar` en `ms-consumidor/src/main/java/cl/duoc/resumenes/config/SecurityConfig.java`
- [X] T005 [P] [US1] `authorities-claim-name=roles` y `authority-prefix=ROLE_` en `application.properties` de ambos servicios

## Phase 3: Pruebas
- [X] T006 [P] `tokenConRoles(...)` y `tokenValido()` con el rol gestor en `JwtTestSupport` de ambos servicios
- [X] T007 [P] [US1] Descarga con el rol descargador en `ms-productor/src/test/java/cl/duoc/eventos/security/TokenValidoTest.java`
- [X] T008 [P] [US1] [US2] [US3] `RolesTest` del productor (200 descarga, 403 resto, gestor 403 en descarga, sin roles 403)
- [X] T009 [P] [US2] [US3] `RolesTest` del consumidor (descargador y sin roles 403, gestor 200)
- [X] T010 `./mvnw test` en ambos servicios: productor 38/38, consumidor 16/16

## Phase 4: Postman y documentación
- [X] T011 Pre-request con dos tokens y descargas con `accessTokenDescargador` en `postman_collection_Exp2.json`, `postman_collection.json` y `postman_collection_RabbitMQ.json`; pasos `06r1`–`06r5` (403) en la colección Exp2
- [X] T012 Claves `clientIdDescargador` / `clientSecretDescargador` (vacías) en `postman_env_Exp2.local.json` (ignorado por git)
- [X] T013 [P] `README.md` y `CLAUDE.md`: roles, 403, Azure, variables de Postman
- [X] T014 [P] `Guia_Pruebas_Postman_Exp2.md` y `Guia_Exp3_CDY2204.odt` (local): paso a paso de Azure y demo de roles

## Phase 5: Validación
- [ ] T015 Configurar Azure según `quickstart.md` §1 (usuario) y verificar los claims `roles` en jwt.ms
- [ ] T016 Merge a `main`, deploy y validación en la EC2 según `quickstart.md` §3
