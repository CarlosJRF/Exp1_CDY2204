<!--
Sync Impact Report
- Versión: 1.0.0 → 1.1.0 (MINOR)
- Cambio: flujo de ramas. `main` pasa a ser la rama principal y la única que despliega
  (recibe Exp2); `development` se mantiene; `Exp2` queda como referencia.
- Archivos alineados: CLAUDE.md, README.md, .github/workflows/deploy.yml.
-->
# Constitución — Microservicio de Eventos con Ticket PDF en S3 (CDY2204)

## Core Principles

### I. Alcance estricto y simplicidad

- El servicio implementa SOLO el CRUD de eventos y la descarga del ticket PDF (`/api/eventos`).
  Cualquier endpoint, dependencia o componente nuevo MUST nacer de una especificación SDD
  aprobada por el usuario.
- MUST NOT agregarse sobreingeniería: abstracciones, capas, patrones o librerías que la
  especificación vigente no exija.
- Las mejoras detectadas que no fueron pedidas MUST presentarse como **sugerencias** para que el
  usuario las revise; MUST NOT implementarse por iniciativa propia.

**Razón**: es un proyecto académico que debe servir de base estable y comprensible para
practicar API Gateway e IDaaS.

### II. Arquitectura en capas

- Es un microservicio monolítico en capas: `controller → service → repository/model`, en el
  paquete `cl.duoc.eventos`.
- `EventoController` solo expone HTTP y delega; `EventoService` concentra la lógica y las
  transacciones; `TicketPdfService` es la **única** clase que accede a S3; `S3Config` crea el
  `S3Client`; `EventoRepository` es un `JpaRepository`.
- Estilo obligatorio: inyección por constructor, `ResponseStatusException` para los errores
  HTTP, sin Lombok, con comentarios breves en español.

**Razón**: la separación por responsabilidades hace que el código sea fácil de probar y de
extender sin acoplar capas.

### III. Consistencia entre BD y S3

- Los datos del evento (`nombre`, `fecha`, `precio`) MUST vivir en PostgreSQL; solo el PDF va a
  S3, con la clave `evento{id}/ticket.pdf`.
- El POST genera el PDF en memoria (PDFBox) y lo sube; el PUT lo regenera y sobrescribe; el
  DELETE lo borra de S3.
- Si S3 falla, la operación MUST responder **502** y la transacción en BD (`@Transactional`)
  MUST revertirse.
- No se usa almacenamiento en disco ni EFS.

**Razón**: el ticket descargable debe corresponder siempre al evento registrado.

### IV. Seguridad: Spring Security + IDaaS, sin secretos en el código

- La capa de seguridad del servicio MUST implementarse con **Spring Security como OAuth2
  Resource Server**, que valida los JWT emitidos por el IDaaS. API Gateway se ubica delante del
  servicio.
- La incorporación de esta capa MUST hacerse mediante una feature SDD; hasta entonces no se
  agrega seguridad improvisada al código.
- MUST NOT incluirse credenciales en el código, en la imagen ni en el repositorio:
  - en la EC2, AWS se accede con el rol `LabInstanceProfile` (cadena de credenciales por
    defecto, IMDS con hop limit 2);
  - los secretos de despliegue viven en GitHub Secrets y en el `.env` de la EC2 (permisos 600).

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
| Framework | Spring Boot 4.1.x (webmvc, data-jpa, validation) |
| Seguridad | Spring Security (OAuth2 Resource Server, JWT del IDaaS) |
| Build | Maven (wrapper `mvnw`) |
| Base de datos | PostgreSQL 16 vía Spring Data JPA / Hibernate |
| Almacenamiento | AWS SDK v2: S3 |
| PDF | Apache PDFBox 3.x |
| Infraestructura | Docker (multi-stage), Docker Compose, GitHub Actions, EC2 en AWS Academy Learner Lab (`us-east-1`) |
| Metodología | Spec-Driven Development con Spec Kit |

**Puntos de entrada**:

- Aplicación: `EventosApplication.main` arranca Spring Boot en el puerto 8080.
- Contenedor: `java -jar app.jar`.
- Despliegue: un push a `main` dispara `.github/workflows/deploy.yml`. El job `build-push`
  publica la imagen en Docker Hub; el job `deploy` entra a la EC2 por SSH y ejecuta
  `compose pull`, `down -v` y `up -d`.

**Flujo de una petición de escritura** (por ejemplo, `POST /api/eventos`):

1. `EventoController` valida el body con `@Valid`.
2. `EventoService` (`@Transactional`) guarda con `saveAndFlush` para obtener el id.
3. `TicketPdfService` genera el PDF y lo sube a S3 con `putObject`.
4. Si S3 falla: 502 y rollback de la BD. Si todo sale bien: 201 con el evento.

Al incorporarse Spring Security, la validación del JWT ocurrirá antes del paso 1.

**Configuración**: solo mediante variables de entorno (`DB_URL`, `DB_USER`, `DB_PASSWORD`,
`S3_BUCKET`, `AWS_REGION`).

## Flujo de trabajo y calidad

- **Ramas**:
  - `main` es la rama principal y la única que despliega (desde 2026-11-30 contiene Exp2);
  - las features nuevas se desarrollan, prueban y validan en `development`;
  - después se fusionan en `main`;
  - MUST NOT hacerse merge a `main` sin la validación previa en `development`;
  - `Exp2` queda como referencia histórica y ya no despliega.
- **SDD**: cada feature sigue `specify → (clarify) → plan → tasks → implement`, y MUST
  verificarse contra esta constitución en el plan.
- **Documentación**: `README.md` y las colecciones Postman (`postman_collection.json`,
  `postman_collection_Exp2.json`) MUST actualizarse con cada cambio de endpoints.
- **Deuda técnica conocida**: se registra como sugerencias. Solo se aborda si el usuario la
  aprueba como feature.
  - No hay pruebas automatizadas (`src/test` no existe).
  - Borrar o sobrescribir en S3 antes del commit puede dejar BD y S3 inconsistentes si el commit
    falla.
  - Las fuentes Standard14 de PDFBox fallan con caracteres fuera de WinAnsi y la API responde 500.
  - La entidad JPA se usa como DTO.
  - Las respuestas 502 exponen el mensaje interno del SDK.
  - Se usa `ddl-auto=update` sin migraciones.
  - En Compose, `depends_on` no tiene healthcheck.
  - El contenedor corre como root.
  - El listado no tiene paginación.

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

**Version**: 1.1.0 | **Ratified**: 2026-11-29 | **Last Amended**: 2026-11-30
