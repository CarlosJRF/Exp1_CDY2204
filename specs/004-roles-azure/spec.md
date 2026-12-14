# Feature Specification: Autorización por roles con Azure (App roles)

**Feature Branch**: `development`

**Created**: 2026-12-14

**Status**: Implementada (pendiente de validar en la EC2)

**Input**: User description: "Evaluar el sistema contra la pauta y las instrucciones de la Exp3 (forma B). Falta
el acceso por roles: crear 2 roles en Azure, uno que permita solo usar el endpoint de descargar tickets y el otro
que permita el uso del resto de endpoints." Decisiones: separación estricta (el rol de gestión no descarga),
dos clientes de Azure (client credentials), los roles los aplica Spring Security (constitución 3.1.0).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - El cliente descargador solo descarga tickets (Priority: P1)

Una aplicación cliente con el rol **Descargador de tickets** puede descargar el ticket PDF de un evento, pero
cualquier otra operación (listar, crear, actualizar o eliminar eventos, comprar, consumir o consultar
resúmenes) le es denegada.

**Why this priority**: es el rol nuevo y el requisito explícito de las instrucciones.

**Independent Test**: con el token del cliente descargador, descargar un ticket (200) e intentar listar eventos,
crear uno, comprar y consumir (403 en todos).

**Acceptance Scenarios**:

1. **Given** un evento procesado y un token con el rol Descargador, **When** se descarga su ticket, **Then** se
   recibe el PDF (200).
2. **Given** un token con el rol Descargador, **When** se llama a cualquier otra ruta del productor o del
   consumidor, **Then** la respuesta es 403 y no se ejecuta ninguna operación (no se publica nada en las colas).

### User Story 2 - El cliente gestor usa el resto de los endpoints (Priority: P1)

Una aplicación cliente con el rol **Gestor de eventos** usa todo lo existente (CRUD de eventos, compras,
resúmenes) igual que antes, pero no puede descargar tickets (separación estricta).

**Independent Test**: ejecutar el ciclo completo con el token del gestor (mismos códigos que antes) y comprobar
que la descarga del ticket con ese token responde 403.

**Acceptance Scenarios**:

1. **Given** un token con el rol Gestor, **When** se ejecuta el ciclo de eventos, compras y resúmenes, **Then** los
   códigos de respuesta son los mismos que en la feature 003.
2. **Given** un token con el rol Gestor, **When** se descarga un ticket, **Then** la respuesta es 403.

### User Story 3 - Tokens sin rol (Priority: P2)

Un token válido del tenant sin ninguno de los dos roles (o con otro rol) no puede usar ninguna ruta.

**Acceptance Scenarios**:

1. **Given** un token válido sin roles, **When** se llama a cualquier ruta, **Then** la respuesta es 403.
2. **Given** una petición sin token o con un token inválido, **When** se llama a cualquier ruta, **Then** la
   respuesta sigue siendo 401.

### Edge Cases

- Un 404 o 400 solo se informa si el rol corresponde: con el rol equivocado siempre es 403.
- Un rol recién asignado en Azure no aparece en tokens emitidos antes: hay que pedir un token nuevo.
- El API Gateway acepta los tokens de ambos clientes (misma audiencia); la denegación por rol la entrega el
  servicio.

## Requirements *(mandatory)*

- **FR-001**: Deben existir 2 roles de aplicación en el IDaaS: `Tickets.Descargar` y `Eventos.Gestionar`.
- **FR-002**: `GET /api/eventos/{id}/ticket` MUST exigir el rol `Tickets.Descargar`.
- **FR-003**: Todas las demás rutas del productor y todas las del consumidor MUST exigir `Eventos.Gestionar`.
- **FR-004**: Un token válido sin el rol requerido MUST recibir 403 (`WWW-Authenticate: Bearer
  error="insufficient_scope"`); sin token o con token inválido sigue siendo 401.
- **FR-005**: Con el rol correcto, los códigos y cuerpos de respuesta no cambian respecto de la feature 003.
- **FR-006**: No se agregan endpoints, rutas de API Gateway ni secretos al repositorio (el secreto del cliente
  descargador vive solo en el environment local de Postman).
- **FR-007**: Las pruebas automáticas cubren los permisos de cada rol sin depender de Azure.

## Success Criteria *(mandatory)*

- **SC-001**: Con el token del descargador, 1 de 10 rutas responde con éxito (la descarga); las 9 restantes, 403.
- **SC-002**: Con el token del gestor, la colección del ciclo completo pasa sin fallos, incluida la descarga
  denegada (403).
- **SC-003**: Las pruebas automáticas de ambos servicios pasan, incluidas las de roles.

## Assumptions

- Flujo client credentials: cada rol se asigna a una aplicación cliente (gestor = cliente actual, que también
  es la app de la API; descargador = app nueva) con *admin consent*.
- Se acordó con el docente usar PostgreSQL y endpoints simplificados (sin estadísticas ni descarga por usuario).
- Reemplaza FR-009 de la feature 001 ("sin roles ni scopes").
