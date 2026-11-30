# Research: Validación de JWT del IDaaS (Resource Server)

Fase 0 del plan. Hallazgos verificados contra Maven Central, el código fuente de Spring Boot 4.1.2
(`spring-boot-security-oauth2-resource-server-4.1.2-sources.jar`) y el endpoint de discovery de Azure.

## R1. Dependencias para Spring Boot 4.1.2

- **Decision**: `spring-boot-starter-oauth2-resource-server` (main) y `spring-boot-starter-security-test`
  (scope `test`). Versiones gestionadas por el parent 4.1.2.
- **Rationale**: en Boot 4 los starters son modulares; ambos existen en Maven Central para 4.1.2
  (HTTP 200). El starter del resource server trae Spring Security, `oauth2-jose` y Nimbus JOSE (usado también
  para firmar tokens en los tests). No existe `spring-boot-starter-oauth2-resource-server-test` (404).
- **Alternatives considered**: `spring-boot-starter-security` + `spring-security-oauth2-jose` sueltos
  (más piezas, mismo resultado); validar el JWT a mano con un filtro propio (viola el principio IV).

## R2. Cómo obtiene el servicio las claves y qué valida

- **Decision**: configurar solo `spring.security.oauth2.resourceserver.jwt.issuer-uri` y
  `spring.security.oauth2.resourceserver.jwt.audiences`, sin `JwtDecoder` propio.
- **Rationale** (verificado en `JwtDecoderConfiguration`):
  - Con `issuer-uri` Boot crea un `SupplierJwtDecoder` **perezoso**: la discovery OIDC y la descarga del JWKS
    ocurren en la primera petición, no al arrancar. El servicio arranca aunque el IDaaS no responda.
  - `getValidator()` agrega `JwtIssuerValidator(issuer-uri)` + validador de `aud` contra `audiences` +
    los validadores por defecto (`exp`/`nbf` con 60 s de tolerancia de reloj). Cubre FR-002 y el edge case de
    desfase de reloj sin código.
  - Nimbus vuelve a descargar el JWKS cuando llega un `kid` desconocido → la rotación de claves del IDaaS no
    requiere reinicio.
  - Discovery verificada: `https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0/.well-known/openid-configuration`
    devuelve `issuer` idéntico al `iss` del token y `jwks_uri` = `.../148bf1e2-.../discovery/v2.0/keys`.
  - Algoritmo por defecto RS256, el que usa Azure.
- **Alternatives considered**: `jwk-set-uri` explícito (una variable más sin beneficio: la discovery ya da la
  URL); `JwtDecoder` propio con validadores (código extra que Boot ya hace, viola el principio I).

## R3. Reglas de autorización y error dispatch

- **Decision**: un `SecurityFilterChain` en `config/SecurityConfig` con:
  `dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()`, `anyRequest().authenticated()`,
  `oauth2ResourceServer(jwt)`, `sessionCreationPolicy(STATELESS)`, `csrf` deshabilitado.
- **Rationale**:
  - `anyRequest().authenticated()` protege las 6 rutas y también las inexistentes (edge case: 401 sin revelar
    rutas).
  - Los 400/404/502 actuales se generan con `ResponseStatusException`/`@Valid` y Boot los renderiza en un
    *error dispatch* a `/error`. Sin permitir el dispatch `ERROR`, ese segundo paso por la cadena puede
    terminar en 401 con cuerpo vacío y romper FR-004. Permitirlo solo para dispatch `ERROR` no abre `/error`
    a peticiones externas (una petición directa a `/error` es dispatch `REQUEST` → 401).
  - STATELESS + sin CSRF: API sin navegador ni cookies (FR-005).
- **Alternatives considered**: `requestMatchers("/error").permitAll()` (abre `/error` a peticiones directas);
  depender del auto-config por defecto de Boot (no fija STATELESS ni CSRF explícitamente).

## R4. Respuestas 401

- **Decision**: usar el `BearerTokenAuthenticationEntryPoint` por defecto.
- **Rationale**: responde 401 con `WWW-Authenticate: Bearer` (sin token) o
  `Bearer error="invalid_token", error_description="..."` (token inválido), según RFC 6750. La descripción es un
  mensaje estándar (p. ej. "Jwt expired at ..."), no expone trazas ni configuración. Cuerpo vacío.
- **Alternatives considered**: entry point propio con cuerpo JSON (no lo pide la spec; principio I).

## R5. IDaaS no disponible (edge case de la spec) — **DECIDIDO: opción A**

- **Hallazgo**: si el servicio no puede contactar al IDaaS (discovery o JWKS), Spring Security lanza una
  `AuthenticationServiceException`, que `BearerTokenAuthenticationFilter` **re-lanza** en vez de pasarla al
  entry point → la petición termina en **500**, no en 401. El token **nunca** se acepta.
- La spec dice "la petición se rechaza (401)". Opciones:
  - **A (recomendada)**: aceptar el comportamiento por defecto y ajustar la spec a "se rechaza con un error del
    servidor (5xx); nunca se acepta". Sin código extra. Semánticamente correcto: el token no es inválido, el
    servicio no pudo verificarlo.
  - **B**: forzar 401 configurando un `AuthenticationFailureHandler` en el filtro de bearer token
    (~10 líneas más en `SecurityConfig`).
- **Decisión del usuario (2026-11-30)**: opción **A**. Se mantiene el 500 por defecto de Spring, sin código extra; la spec se ajustó.

## R6. Pruebas automatizadas sin el IDaaS real

- **Decision**: `@WebMvcTest(EventoController.class)` + `@Import(SecurityConfig.class)` + `@MockitoBean EventoService`.
  En los tests:
  - se genera un par RSA en memoria y se sirve su JWKS con el `HttpServer` del JDK en un puerto libre;
  - `@DynamicPropertySource` fija `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` a ese servidor;
  - `issuer-uri` y `audiences` se toman de `application.properties` (los valores reales de producción);
  - los tokens se firman con Nimbus variando un claim a la vez (válido, expirado, otro `iss`, otra `aud`,
    firma de otra clave).
- **Rationale** (verificado):
  - `WebMvcTest.imports` del módulo incluye `OAuth2ResourceServerAutoConfiguration` → el slice arma el decoder real.
  - Con `jwk-set-uri` presente gana `jwtDecoderByJwkKeySetUri` (la condición de `issuer-uri` no aplica), pero
    `getValidator()` sigue agregando el validador de `issuer-uri` y `audiences` → se prueban **los mismos
    validadores y valores** que en producción; solo cambia el origen de las claves.
  - No se usa el post-processor `jwt()` de `spring-security-test` para los casos de rechazo, porque se salta la
    decodificación y no probaría issuer/audiencia/expiración.
  - Sin dependencias nuevas (HttpServer es del JDK, Nimbus viene con el starter). No necesita BD ni S3.
- **Alternatives considered**: `public-key-location` (Boot lo descarta si `issuer-uri` está definido —
  `KeyValueCondition`); WireMock/MockWebServer (dependencia extra); `@SpringBootTest` (requiere PostgreSQL y S3).

## R7. Variables de entorno, compose y workflow

- **Decision**:
  - `application.properties`: `issuer-uri=${JWT_ISSUER_URI:<issuer Duoc9b>}`,
    `audiences=${JWT_AUDIENCE:<client id>}`.
  - `docker-compose.yml`: `JWT_ISSUER_URI: ${JWT_ISSUER_URI:-<issuer>}` y `JWT_AUDIENCE: ${JWT_AUDIENCE:-<aud>}`.
  - `deploy.yml`: toma `vars.JWT_ISSUER_URI` y `vars.JWT_AUDIENCE` (GitHub **Variables**, no Secrets: no son
    secretos), los agrega a `envs:` y al `printf` que escribe `~/eventos/.env`.
- **Rationale**: en compose, `${VAR:-default}` trata el valor vacío como no definido. Es necesario porque si el
  contenedor recibe `JWT_ISSUER_URI=""`, el placeholder de Spring usa el string vacío (no el default), el
  decoder no se crea y el servicio no arranca. Así, si las Variables de GitHub no existen, todo cae al default.
- **Alternatives considered**: GitHub Secrets (no son secretos; ocultarlos complica la depuración); valores fijos
  sin variables (viola FR-006).

## R8. Colecciones Postman

- **Decision**: `postman_collection_Exp2.json` no cambia (ya autentica todo). `postman_collection.json` (local)
  recibe la misma auth OAuth2 + pre-request y usa el mismo environment local `postman_env_Exp2.local.json`.
  Se añade a Exp2 un paso que verifica 401 sin token en una ruta GET (además del POST ya existente).
- **Rationale**: FR-011; reutiliza el mecanismo ya validado y mantiene el secret fuera de git.

## R9. Endpoint público de metadata del recurso (hallazgo en la EC2)

- **Hallazgo** (2026-11-30, validación en la EC2): Spring Security 7.1.2 registra siempre
  `OAuth2ProtectedResourceMetadataFilter`, que responde **sin autenticación** en
  `GET /.well-known/oauth-protected-resource` (RFC 9728). La DSL no ofrece `disable()` y la clase es `final`.
  Contradice el supuesto de la spec "ninguna ruta pública queda abierta".
- **Decision** (usuario, opción A): quitar el filtro de la cadena ya construida en `SecurityConfig`
  (`getFilters().removeIf(...)`); el endpoint pasa a exigir token (401). Test: `AccesoSinTokenTest.metadataDelRecursoNoEsPublica`.
- **Limitación conocida**: `BearerTokenAuthenticationEntryPoint` sigue agregando `resource_metadata="..."` a la
  cabecera `WWW-Authenticate` de los 401 (no hay forma de omitirlo sin un entry point propio). Solo anuncia una URL
  que ahora responde 401; no expone datos.
