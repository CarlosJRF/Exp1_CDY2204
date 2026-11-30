# Implementation Plan: Validación de JWT del IDaaS en el microservicio (Resource Server)

**Branch**: `development` (se fusiona en `Exp2` tras validar) | **Date**: 2026-11-30 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/001-jwt-resource-server/spec.md`

## Summary

El microservicio pasa a validar por sí mismo el JWT de Azure (Entra ID, tenant Duoc9b) en todas sus rutas,
como defensa en profundidad detrás del JWT Authorizer del API Gateway. Se implementa con el auto-config de
Spring Boot para OAuth2 Resource Server (`issuer-uri` + `audiences` por variables de entorno) y un único
`SecurityFilterChain` stateless. Se agregan las primeras pruebas automatizadas del repositorio, que firman
tokens con una clave local y prueban los mismos validadores que producción, sin depender de Azure, BD ni S3.

## Technical Context

**Language/Version**: Java 21

**Primary Dependencies**: Spring Boot 4.1.2 (webmvc, data-jpa, validation) + **nuevo**
`spring-boot-starter-oauth2-resource-server`; test: **nuevo** `spring-boot-starter-security-test`

**Storage**: PostgreSQL 16 y S3 sin cambios (la feature no toca datos)

**Testing**: JUnit 5 + `@WebMvcTest` + MockMvc; JWKS servido con `com.sun.net.httpserver.HttpServer`; tokens
firmados con Nimbus JOSE (ya incluido en el starter)

**Target Platform**: contenedor Linux en EC2 (Ubuntu 26.04), detrás de API Gateway HTTP API (stage `DEV`)

**Project Type**: web-service (microservicio REST monolítico en capas)

**Performance Goals**: sin metas nuevas; la validación es local tras la primera descarga del JWKS (cacheado)

**Constraints**: sin secretos en código/imagen/repo; el servicio debe arrancar aunque Azure no responda
(decoder perezoso); EC2 con ~1 GB de RAM (sin componentes adicionales)

**Scale/Scope**: 6 rutas, 1 clase nueva de configuración, 4 clases de test (base + 1 por historia), 2 variables de entorno

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principio | Evaluación | Estado |
|-----------|------------|--------|
| I. Alcance estricto y simplicidad | No agrega endpoints. Una sola clase nueva (`SecurityConfig`); el decoder y los validadores los provee el auto-config de Boot. Sin librerías de test extra. Lo no pedido (constitución, deuda técnica) queda como sugerencia. | ✅ |
| II. Arquitectura en capas | `SecurityConfig` vive en `config/` junto a `S3Config`. Controller, services y repository no cambian. Inyección por constructor, sin Lombok, comentarios en español. | ✅ |
| III. Consistencia BD/S3 | Sin cambios: el filtro rechaza antes de llegar al controlador, por lo que una petición rechazada no toca BD ni S3. | ✅ |
| IV. Seguridad (Spring Security + IDaaS, sin secretos) | Implementa exactamente lo exigido: Spring Security como OAuth2 Resource Server. Solo se configuran emisor y audiencia (no secretos); el client secret nunca llega al servicio. | ✅ |
| V. Comportamiento del asistente | La decisión R5 (código ante IDaaS caído) se consultó al usuario: opción A. | ✅ |
| Flujo `development → Exp2` | Implementación y validación en `development`; merge a `Exp2` solo tras quickstart pasos 1–2. | ✅ |
| Documentación | README, CLAUDE.md y ambas colecciones Postman se actualizan (FR-011). | ✅ |

**Re-check post-diseño**: sin violaciones. Complexity Tracking vacío.

**Observación de gobernanza** (no bloquea, requiere aprobación del usuario para enmendar): la constitución
lista las variables de configuración (`DB_URL`, …, `AWS_REGION`) y como deuda técnica "No hay pruebas
automatizadas". Tras esta feature ambas afirmaciones quedan desactualizadas → sugerir enmienda PATCH.

## Project Structure

### Documentation (this feature)

```text
specs/001-jwt-resource-server/
├── plan.md                       # este archivo
├── research.md                   # Fase 0: decisiones verificadas (R1–R8)
├── data-model.md                 # Fase 1: claims validados y configuración
├── quickstart.md                 # Fase 1: guía de validación
├── contracts/
│   └── autenticacion-http.md     # Fase 1: contrato HTTP de autenticación
├── checklists/requirements.md    # calidad de la spec
└── tasks.md                      # Fase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
pom.xml                                            # + oauth2-resource-server, + security-test (test)
src/main/java/cl/duoc/eventos/
└── config/
    ├── S3Config.java                              # sin cambios
    └── SecurityConfig.java                        # NUEVO: SecurityFilterChain stateless + JWT
src/main/resources/application.properties          # + issuer-uri y audiences desde JWT_ISSUER_URI / JWT_AUDIENCE
src/test/java/cl/duoc/eventos/
└── security/
    ├── JwtTestSupport.java                        # NUEVO: base @WebMvcTest, JWKS local y helpers de tokens
    ├── AccesoSinTokenTest.java                    # NUEVO: US1
    ├── TokenValidoTest.java                       # NUEVO: US2
    └── TokenAjenoTest.java                        # NUEVO: US3
docker-compose.yml                                 # + JWT_ISSUER_URI / JWT_AUDIENCE con default
.github/workflows/deploy.yml                       # + vars.JWT_ISSUER_URI / vars.JWT_AUDIENCE → .env
postman_collection.json                            # + auth OAuth2 + pre-request (igual que Exp2)
postman_collection_Exp2.json                       # + paso 401 en un GET
README.md, CLAUDE.md                               # documentación de seguridad y variables
```

**Structure Decision**: se mantiene el proyecto único Maven en capas (`cl.duoc.eventos`). Lo nuevo de
producción es solo `config/SecurityConfig`; los tests se ubican en `src/test/java/cl/duoc/eventos/security/`.

## Diseño

### `SecurityConfig` (research R3, R4)

- `@Configuration` con un `@Bean SecurityFilterChain`:
  - `authorizeHttpRequests`: `dispatcherTypeMatchers(ERROR).permitAll()`, `anyRequest().authenticated()`;
  - `oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))`;
  - `sessionManagement(STATELESS)`; `csrf(disable)`.
- Sin `JwtDecoder` propio: el auto-config crea un `SupplierJwtDecoder` desde `issuer-uri` con validadores de
  emisor, audiencia y tiempo (research R2).

### Configuración (research R7)

```properties
spring.security.oauth2.resourceserver.jwt.issuer-uri=${JWT_ISSUER_URI:https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0}
spring.security.oauth2.resourceserver.jwt.audiences=${JWT_AUDIENCE:4136d298-a33e-4e61-b0e7-56bdff1ba567}
```

Compose usa `${VAR:-default}` y el workflow escribe las GitHub Variables en `.env`; un valor vacío cae al
default en compose, evitando que Spring reciba un emisor vacío y no arranque.

### Pruebas (research R6)

`JwtTestSupport` (`@WebMvcTest(EventoController.class)`, `@Import(SecurityConfig.class)`,
`@MockitoBean EventoService`) como base, con una clase de test por historia (US1, US2, US3):

| Caso | Esperado |
|------|----------|
| Sin token (GET lista, POST, ruta inexistente) | 401 + `WWW-Authenticate` empieza con `Bearer` |
| Token expirado | 401 |
| `iss` distinto | 401 |
| `aud` distinto | 401 |
| Firmado con otra clave | 401 |
| Token válido, GET lista | 200 |
| Token válido, id inexistente (servicio lanza 404) | 404 con el cuerpo de error habitual (verifica dispatch `ERROR`) |
| Token válido, POST con body inválido | 400 |

## Decisión tomada

**R5 – IDaaS no disponible**: el usuario eligió la **opción A** (2026-11-30). Se mantiene el **500** por defecto
de Spring (el token nunca se acepta), sin código extra. La spec se ajustó en consecuencia.

## Complexity Tracking

Sin violaciones de la constitución que justificar.
