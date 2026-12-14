# Implementation Plan: Autorización por roles con Azure (App roles)

**Branch**: `development` | **Date**: 2026-12-14 | **Spec**: [spec.md](spec.md)

## Summary

Los 2 App roles de Azure llegan en el claim `roles`. Spring Boot los convierte en autoridades `ROLE_<valor>` con
`spring.security.oauth2.resourceserver.jwt.authorities-claim-name=roles` y `authority-prefix=ROLE_` (sin escribir un
converter). Cada `SecurityConfig` reemplaza `anyRequest().authenticated()` por reglas `hasRole`:

| Servicio | Regla |
|----------|-------|
| Productor | `GET /api/eventos/*/ticket` → `Tickets.Descargar`; resto → `Eventos.Gestionar` |
| Consumidor | todo → `Eventos.Gestionar` |

## Technical Context

Java 21, Spring Boot 4.1.2, Spring Security 7 (OAuth2 Resource Server). Tests `@WebMvcTest` con JWKS local
(`JwtTestSupport`): el token de prueba agrega el claim `roles`. API Gateway HTTP API sin cambios: su JWT
Authorizer solo evalúa scopes (`scp`) y los tokens client credentials traen `roles`.

## Constitution Check (3.1.0)

| Principio | Cumple |
|-----------|--------|
| I. Alcance | Sí: sin endpoints ni rutas nuevas |
| II. Capas | Sí: solo `config/SecurityConfig` y propiedades |
| IV. Seguridad | Sí: roles según la enmienda 3.1.0; secretos del cliente nuevo solo en el environment local |
| V. Asistente | Sí: decisiones confirmadas por el usuario (separación estricta, dos clientes) |

## Archivos

- `ms-productor/.../config/SecurityConfig.java`, `ms-consumidor/.../config/SecurityConfig.java` (constantes
  `ROL_GESTOR`, `ROL_DESCARGA` y reglas).
- `application.properties` de ambos servicios (claim de autoridades y prefijo).
- Tests: `JwtTestSupport` (`tokenConRoles`, `tokenValido` = gestor), `TokenValidoTest` (descarga con el rol
  descargador), `RolesTest` nuevo en cada servicio.
- Postman: pre-request con dos tokens (`accessToken`, `accessTokenDescargador`); las descargas usan el token del
  descargador; pasos `06r1`–`06r5` (403) en `postman_collection_Exp2.json`.
- Docs: `README.md`, `CLAUDE.md`, `Guia_Pruebas_Postman_Exp2.md`, `Guia_Exp3_CDY2204.odt`, nota en spec 001.

Configuración de Azure (manual): [quickstart.md](quickstart.md).
