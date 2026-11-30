---

description: "Tareas de implementación de la feature 001-jwt-resource-server"
---

# Tasks: Validación de JWT del IDaaS en el microservicio (Resource Server)

**Input**: Design documents from `specs/001-jwt-resource-server/`

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/autenticacion-http.md, quickstart.md

**Tests**: SÍ se incluyen: la spec los exige (FR-010, SC-003). No requieren IDaaS, BD ni S3 (research R6).

**Organization**: tareas agrupadas por historia de usuario (US1–US4 de spec.md).

**Rama**: todo se implementa y valida en `development`. El merge a `Exp2` (despliegue) es la última tarea y
requiere la aprobación del usuario.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: puede ejecutarse en paralelo (archivos distintos, sin dependencias pendientes)
- **[Story]**: historia de usuario a la que pertenece (US1, US2, US3, US4)

## Convenciones

- Paquete `cl.duoc.eventos`. Producción en `src/main/java/cl/duoc/eventos/`, tests en
  `src/test/java/cl/duoc/eventos/security/` (el directorio `src/test` aún no existe).
- Estilo (constitución II): inyección por constructor, sin Lombok, comentarios breves en español.
- Valores del tenant (no son secretos):
  - Emisor: `https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0`
  - Audiencia: `4136d298-a33e-4e61-b0e7-56bdff1ba567`
- **Nunca** escribir el client secret en archivos versionados; solo vive en `postman_env_Exp2.local.json`
  (ignorado por git).

---

## Phase 1: Setup

**Purpose**: dependencias y configuración base

- [X] T001 Agregar en `pom.xml` la dependencia `org.springframework.boot:spring-boot-starter-oauth2-resource-server`
  (sin versión, la gestiona el parent 4.1.2) junto a los demás starters, y
  `org.springframework.boot:spring-boot-starter-security-test` con `<scope>test</scope>` junto a los demás
  `*-test`. Verificar con `./mvnw -q -DskipTests package` (research R1).
- [X] T002 Agregar en `src/main/resources/application.properties`, con un comentario en español, las propiedades
  (research R2/R7, data-model):
  `spring.security.oauth2.resourceserver.jwt.issuer-uri=${JWT_ISSUER_URI:https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0}`
  y `spring.security.oauth2.resourceserver.jwt.audiences=${JWT_AUDIENCE:4136d298-a33e-4e61-b0e7-56bdff1ba567}`.
  **No** definir `jwk-set-uri` ni `public-key-location` en producción.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: la cadena de seguridad y la infraestructura de pruebas que usan todas las historias

- [X] T003 Crear `src/main/java/cl/duoc/eventos/config/SecurityConfig.java` (`@Configuration`) con un
  `@Bean SecurityFilterChain securityFilterChain(HttpSecurity http)` que configure (research R3/R4):
  `authorizeHttpRequests(a -> a.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll().anyRequest().authenticated())`,
  `oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))`,
  `sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))` y `csrf(c -> c.disable())`.
  Sin `JwtDecoder` propio, sin entry point ni failure handler propios (IDaaS caído → 500 por defecto, decisión R5 opción A).
  Comentario breve explicando por qué se permite el dispatch `ERROR` (conservar los cuerpos 400/404/502).
- [X] T004 [P] Crear `src/test/java/cl/duoc/eventos/security/JwtTestSupport.java`: clase base abstracta anotada con
  `@WebMvcTest(EventoController.class)` e `@Import(SecurityConfig.class)`, con `@MockitoBean EventoService eventos`
  y `@Autowired MockMvc mvc` protegidos. Debe:
  - generar en un bloque estático un `RSAKey` de 2048 bits con `kid` (Nimbus `RSAKeyGenerator`) y un segundo
    `RSAKey` "ajeno" para probar firmas inválidas;
  - levantar un `com.sun.net.httpserver.HttpServer` en `localhost` puerto 0 que sirva en `/keys` el JWKS
    **público** de la clave principal (`application/json`);
  - un `@DynamicPropertySource` que fije `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` a
    `http://localhost:<puerto>/keys` (issuer-uri y audiences NO se sobreescriben: se usan los de
    `application.properties`);
  - helpers: `String token(JWTClaimsSet claims, RSAKey clave)` (RS256, header con `kid`),
    `JWTClaimsSet.Builder claimsValidos()` (iss = emisor del tenant, aud = audiencia del tenant,
    `exp` = ahora + 5 min, `iat` = ahora) y `String tokenValido()`.

**Checkpoint**: `./mvnw -q -DskipTests package` compila; la app exige token en todas las rutas.

---

## Phase 3: User Story 1 – Bloquear el acceso sin token (Priority: P1) 🎯 MVP

**Goal**: ninguna ruta responde sin un token; las peticiones rechazadas no tocan BD ni S3.

**Independent Test**: `./mvnw -q test -Dtest=AccesoSinTokenTest` pasa; en la EC2 las 6 rutas sin token → 401
(quickstart §3).

- [X] T005 [US1] Crear `src/test/java/cl/duoc/eventos/security/AccesoSinTokenTest.java` (extiende `JwtTestSupport`) con pruebas
  que verifiquen 401 y cabecera `WWW-Authenticate` que empieza con `Bearer` para: `GET /api/eventos`,
  `GET /api/eventos/1`, `POST /api/eventos` (body JSON válido), `PUT /api/eventos/1`, `DELETE /api/eventos/1`,
  `GET /api/eventos/1/ticket`; `Authorization: Basic dXNlcjpwYXNz` → 401; `Authorization: Bearer abc.def.ghi`
  → 401; `GET /no-existe` sin token → 401. En cada caso `verifyNoInteractions(eventos)` (FR-001, FR-003,
  contrato, edge cases).
- [X] T006 [US1] Ejecutar `./mvnw -q test -Dtest=AccesoSinTokenTest` y corregir hasta que pase.

**Checkpoint**: US1 cerrada a nivel de código.

---

## Phase 4: User Story 2 – Operar normalmente con token válido (Priority: P1)

**Goal**: con un token válido las respuestas son idénticas a las de hoy (FR-004).

**Independent Test**: `./mvnw -q test -Dtest=TokenValidoTest` pasa y `postman_collection.json` pasa en local con
el environment (quickstart §2).

- [X] T007 [P] [US2] Crear `src/test/java/cl/duoc/eventos/security/TokenValidoTest.java` (extiende `JwtTestSupport`), todas
  las peticiones con `Authorization: Bearer <tokenValido()>` y el servicio simulado:
  `GET /api/eventos` → 200; `GET /api/eventos/1` → 200; `POST /api/eventos` con
  `{"nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000}` → 201; `PUT /api/eventos/1` → 200;
  `DELETE /api/eventos/1` → 204; `GET /api/eventos/1/ticket` → 200 con `Content-Type: application/pdf`;
  `POST` con `{"nombre":"","precio":-1}` → 400; `buscar(99)` lanza `ResponseStatusException(NOT_FOUND)` →
  404 con cuerpo JSON cuyo campo `status` es 404 (verifica el dispatch `ERROR`); `crear(...)` lanza
  `ResponseStatusException(BAD_GATEWAY)` → 502.
- [X] T008 [P] [US2] Actualizar `postman_collection.json` (local): agregar a nivel de colección el mismo bloque `auth`
  OAuth2 y el mismo `event` pre-request que `postman_collection_Exp2.json`, las variables `tokenUrl`,
  `clientId`, `scope`, `clientSecret` (vacía), `accessToken` y `tokenExpira` con los mismos valores, y en
  `info.description` indicar que se usa con `-e postman_env_Exp2.local.json`. Mantener `baseUrl` =
  `http://localhost:8080`. Validar el JSON con `python3 -m json.tool`.
- [X] T009 [P] [US2] Actualizar `postman_collection_Exp2.json`: agregar después de `00 Crear evento sin token (401)` un
  request `00b Listar eventos sin token (401)` (`GET {{baseUrl}}/api/eventos`, `auth: noauth`) con tests
  `Status 401`. No tocar el resto. Validar el JSON con `python3 -m json.tool`.
- [X] T010 [US2] Ejecutar `./mvnw -q test -Dtest=TokenValidoTest` y corregir hasta que pase.

**Checkpoint**: US1 + US2 = MVP funcional (rechazo sin token + operación normal con token).

---

## Phase 5: User Story 3 – Rechazar tokens ajenos (Priority: P2)

**Goal**: tokens con firma, vigencia, emisor o audiencia incorrectos → 401 (FR-002).

**Independent Test**: `./mvnw -q test -Dtest=TokenAjenoTest` pasa.

- [X] T011 [P] [US3] Crear `src/test/java/cl/duoc/eventos/security/TokenAjenoTest.java` (extiende `JwtTestSupport`) con
  `GET /api/eventos` y cabecera `WWW-Authenticate` que contiene `invalid_token`, más `verifyNoInteractions(eventos)`,
  para: token con `exp` hace 5 min (más que la tolerancia de 60 s) → 401; `nbf` dentro de 5 min → 401;
  `iss` = `https://login.microsoftonline.com/00000000-0000-0000-0000-000000000000/v2.0` → 401;
  `aud` = `00000000-0000-0000-0000-000000000000` → 401; firmado con la clave ajena → 401.
- [X] T012 [US3] Ejecutar `./mvnw -q test -Dtest=TokenAjenoTest` y corregir hasta que pase.

---

## Phase 6: User Story 4 – Emisor y audiencia por variables de entorno (Priority: P3)

**Goal**: configurar emisor/audiencia en local y en la EC2 sin recompilar (FR-006, FR-008).

**Independent Test**: `docker compose config` muestra las variables con sus defaults; tras desplegar, el `.env` de
la EC2 contiene `JWT_ISSUER_URI` y `JWT_AUDIENCE`.

- [X] T013 [P] [US4] En `docker-compose.yml`, servicio `app.environment`, agregar con un comentario en español
  `JWT_ISSUER_URI: ${JWT_ISSUER_URI:-https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0}` y
  `JWT_AUDIENCE: ${JWT_AUDIENCE:-4136d298-a33e-4e61-b0e7-56bdff1ba567}` (el `:-` evita pasar un valor vacío,
  research R7). Verificar con `docker compose config`.
- [X] T014 [P] [US4] En `.github/workflows/deploy.yml`, paso `Desplegar en EC2`: agregar al bloque `env:`
  `JWT_ISSUER_URI: ${{ vars.JWT_ISSUER_URI }}` y `JWT_AUDIENCE: ${{ vars.JWT_AUDIENCE }}`; agregarlas a
  `envs:`; y extender el `printf` que escribe `.env` con `JWT_ISSUER_URI=%s\nJWT_AUDIENCE=%s\n` y sus dos
  argumentos. No usar Secrets (no son secretos). No cambiar nada más del workflow.

---

## Phase 7: Polish y validación

- [X] T015 [P] Actualizar `README.md`: sección de seguridad (todas las rutas exigen `Authorization: Bearer`,
  cómo obtener el token por client credentials sin incluir el secret, 401/500 según
  `contracts/autenticacion-http.md`), variables `JWT_ISSUER_URI`/`JWT_AUDIENCE`, comando `./mvnw test`, y
  que ambas colecciones usan `-e postman_env_Exp2.local.json`.
- [X] T016 [P] Actualizar `CLAUDE.md`: en *Alcance* indicar que la seguridad ya está implementada (Resource Server
  con JWT de Azure, tenant Duoc9b, detrás del JWT Authorizer del API Gateway); agregar `config/SecurityConfig`
  en *Código* y los tests en `src/test/.../security`; agregar `JWT_ISSUER_URI` y `JWT_AUDIENCE` a la tabla de
  variables; agregar 401 a la tabla de endpoints; agregar las GitHub Variables al apartado de despliegue.
- [X] T017 Ejecutar la suite completa `./mvnw -q test` (SC-003) y `./mvnw -q -DskipTests package`.
- [ ] T018 ⏭️ OMITIDA por decisión del usuario (2026-11-30: se valida directamente en la EC2). Validación local (quickstart §2): `docker compose up -d --build`; `curl -i http://localhost:8080/api/eventos`
  → 401 con `WWW-Authenticate: Bearer`; `postman collection run postman_collection.json -e postman_env_Exp2.local.json`
  sin fallos; `docker compose down`. Requiere `S3_BUCKET` y credenciales AWS del Learner Lab en el entorno
  local: si no están disponibles, informarlo al usuario en vez de omitirlo en silencio.
- [X] T019 Verificar que no hay secretos versionados (SC-004): ejecutar el `git grep` del quickstart §4 y
  confirmar que `postman_env_Exp2.local.json` sigue ignorado (`git check-ignore`).
- [X] T020 Commit y push a `development` con mensaje en español y la línea de coautoría.
- [X] T021 **Solo con aprobación explícita del usuario**: merge de `development` en `Exp2`, push, seguir el
  workflow de despliegue y ejecutar quickstart §3 (6 rutas directas a la EC2 sin token → 401, SC-001;
  `postman_collection_Exp2.json` por el API Gateway sin fallos, SC-002). Reportar resultados.
- [X] T022 [US1] (Hallazgo en la EC2, research R9) Agregar `metadataDelRecursoNoEsPublica` en
  `src/test/java/cl/duoc/eventos/security/AccesoSinTokenTest.java` (`GET /.well-known/oauth-protected-resource`
  sin token → 401) y quitar `OAuth2ProtectedResourceMetadataFilter` de la cadena en
  `src/main/java/cl/duoc/eventos/config/SecurityConfig.java`. Suite completa: 24 tests OK.

---

## Dependencies & Execution Order

- **Setup (T001–T002)** → **Foundational (T003–T004)** → historias.
- **US1 (T005–T006)** y **US2 (T007–T010)** dependen solo de Foundational; US2 no depende de US1.
- **US3 (T011–T012)** depende solo de Foundational.
- **US4 (T013–T014)** no depende de código Java; puede hacerse en cualquier momento tras Setup.
- **Polish**: T015–T016 tras definir todo; T017 tras T005/T007/T011; T018 tras T008 y T013; T019 → T020 → T021.

```text
T001 → T002 → T003 ─┬─ T005 → T006
            T004 ───┼─ T007 → T010     (T008, T009 en paralelo)
                    ├─ T011 → T012
                    └─ (T013, T014 en paralelo)
                         ↓
         T015, T016 → T017 → T018 → T019 → T020 → T021 (aprobación)
```

## Parallel Execution Examples

- Tras T003: `T004` en paralelo con `T013` y `T014` (archivos distintos).
- Tras T004: `T005`, `T007`, `T011` (tres clases de test distintas) y `T008`, `T009` (colecciones).
- Polish: `T015` y `T016` en paralelo.

## Implementation Strategy

1. **MVP (US1 + US2)**: T001–T010. El servicio rechaza sin token y opera igual con token. Validable en local.
2. **Incremento US3**: T011–T012, que confirma emisor/audiencia/expiración con pruebas.
3. **Incremento US4**: T013–T014, que hace configurable el despliegue.
4. **Cierre**: T015–T020 en `development`; T021 (despliegue a `Exp2`) solo tras la aprobación del usuario.

## Notas

- La plan.md mencionaba un único `SeguridadJwtTest`; se dividió en `JwtTestSupport` + una clase por historia
  para que cada historia sea verificable por separado (mismo diseño de research R6).
- T007: MockMvc no ejecuta el *error dispatch* del contenedor, así que el test verifica solo el código 404; el
  cuerpo de error (dispatch `ERROR` permitido) se verifica en la EC2 con un token real.
- Sugerencia fuera de alcance (requiere aprobación): enmienda PATCH de la constitución para listar las nuevas
  variables y retirar "No hay pruebas automatizadas" de la deuda técnica.
