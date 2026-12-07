# Feature Specification: Resumen de compra por cola de mensajes (productor / consumidor)

**Feature Branch**: `development`

**Created**: 2026-12-07

**Status**: Draft

**Input**: User description: "Configurar y levantar un servicio de colas MQ. La creación del resumen de compra
(semana 1) envía la boleta a la cola, y un nuevo endpoint la consume y guarda el resumen de compra en una tabla
nueva de una BD. Se simulan dos microservicios (productor y consumidor) en la misma EC2 y el mismo despliegue."

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Comprar entradas y emitir la boleta a la cola (Priority: P1)

Un cliente autenticado compra una cantidad de entradas para un evento existente. El sistema calcula el resumen
de compra (boleta) con el precio unitario del evento y el total, se lo devuelve como acuse de recibo y deja la
boleta en la cola para que el área de registro la procese después.

**Why this priority**: es el origen de todo el flujo; sin boletas en la cola no hay nada que consumir.

**Independent Test**: con un evento creado, enviar una compra válida y comprobar que la respuesta contiene la
boleta y que la cola muestra un mensaje pendiente en la consola de administración.

**Acceptance Scenarios**:

1. **Given** un evento con precio 25000, **When** se compran 2 entradas, **Then** la respuesta es "aceptada"
   con una boleta de total 50000, un código único y la fecha de compra, y la cola tiene un mensaje más.
2. **Given** un evento inexistente, **When** se intenta comprar, **Then** se responde "no encontrado" y la cola
   no cambia.
3. **Given** una cantidad menor a 1 o sin evento indicado, **When** se intenta comprar, **Then** se responde
   "solicitud inválida" y la cola no cambia.
4. **Given** el servicio de colas caído, **When** se intenta comprar, **Then** se responde "error de
   dependencia" (502) y no se informa una boleta como emitida.

---

### User Story 2 - Consumir una boleta y registrar el resumen (Priority: P1)

Un operador autenticado pide al servicio consumidor procesar la siguiente boleta pendiente. El servicio la toma
de la cola, la guarda como resumen de compra en su propia base de datos y devuelve el registro creado.

**Why this priority**: es el requisito central del caso (consumo por un endpoint y persistencia en tabla nueva).

**Independent Test**: con una boleta en la cola, llamar al endpoint de consumo y verificar el resumen devuelto,
que la cola quedó vacía y que la tabla tiene el registro.

**Acceptance Scenarios**:

1. **Given** una boleta pendiente, **When** se consume, **Then** se responde "creado" con el resumen guardado y
   la cola queda con un mensaje menos.
2. **Given** la cola vacía, **When** se consume, **Then** se responde "sin contenido" (204) y no se crea nada.
3. **Given** tres boletas pendientes, **When** se consume una vez, **Then** se procesa solo una (la más antigua)
   y quedan dos.
4. **Given** una boleta pendiente y la base de datos no disponible, **When** se consume, **Then** se responde
   502 y la boleta sigue en la cola.

---

### User Story 3 - Consultar los resúmenes registrados (Priority: P2)

Un operador autenticado lista los resúmenes de compra registrados o consulta uno por su identificador.

**Why this priority**: permite verificar el resultado del consumo; no es imprescindible para el flujo.

**Independent Test**: tras consumir boletas, listar y obtener por id.

**Acceptance Scenarios**:

1. **Given** dos resúmenes registrados, **When** se listan, **Then** aparecen ambos.
2. **Given** un id inexistente, **When** se consulta, **Then** se responde "no encontrado".

---

### User Story 4 - Acceso protegido en ambos servicios (Priority: P1)

Todas las operaciones de compra, consumo y consulta exigen un token válido del proveedor de identidad, igual que
el CRUD de eventos existente.

**Why this priority**: requisito de seguridad vigente del proyecto.

**Independent Test**: llamar a cada ruta nueva sin token y con token inválido.

**Acceptance Scenarios**:

1. **Given** una petición sin token o con token inválido a cualquier ruta nueva, **When** se envía, **Then** se
   responde 401 y no se publica ni consume ninguna boleta.

### Edge Cases

- El evento se borra después de emitir la boleta: el resumen se registra igual con los datos copiados en la boleta.
- La misma boleta llega dos veces (reentrega): no se duplica el registro (código de boleta único).
- El servicio de colas está caído al consumir: 502, nada se registra.
- Mensaje en la cola que no es una boleta válida: no se registra, se responde 502 y el mensaje se descarta
  para no bloquear la cola.
- Tras un despliegue la base de datos se reinicia; los mensajes pendientes también se pierden (aceptado).

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: El sistema MUST contar con un servicio de colas de mensajes desplegado junto a los microservicios,
  con una consola de administración accesible con usuario y clave no versionados.
- **FR-002**: El productor MUST permitir crear un resumen de compra indicando evento y cantidad (entero ≥ 1).
- **FR-003**: La boleta MUST incluir: código único, id y nombre del evento, fecha del evento, cantidad, precio
  unitario (precio vigente del evento), total (precio × cantidad) y fecha/hora de compra.
- **FR-004**: El productor MUST publicar la boleta en la cola y responder 202 con la boleta; MUST NOT guardar
  la compra en su base de datos.
- **FR-005**: El productor MUST responder 400 si el body es inválido, 404 si el evento no existe y 502 si la
  cola no acepta el mensaje.
- **FR-006**: El consumidor MUST exponer una operación que extraiga UNA boleta por llamada (orden de llegada) y
  la guarde como resumen de compra en una tabla nueva de su propia base de datos, respondiendo 201 con el
  registro, o 204 si no hay boletas.
- **FR-007**: Una boleta MUST eliminarse de la cola solo después de quedar guardada; si el guardado falla,
  MUST permanecer en la cola y la respuesta MUST ser 502.
- **FR-008**: El consumidor MUST permitir listar los resúmenes y obtener uno por id (404 si no existe).
- **FR-009**: Todas las rutas de ambos servicios MUST exigir un token válido del proveedor de identidad
  (401 en caso contrario).
- **FR-010**: Ambos servicios, la cola y la base de datos MUST desplegarse en la misma instancia con el mismo
  flujo de despliegue automático existente.
- **FR-011**: Los endpoints existentes de eventos y tickets MUST seguir funcionando sin cambios.

### Key Entities

- **Boleta (resumen de compra en tránsito)**: mensaje publicado por el productor; contiene los datos de FR-003.
- **Resumen de compra (registrado)**: la boleta persistida por el consumidor, con su id propio y la fecha de
  registro; el código de boleta es único.
- **Evento**: entidad existente; aporta nombre, fecha y precio a la boleta.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: El 100 % de las compras aceptadas generan exactamente un mensaje en la cola.
- **SC-002**: El 100 % de las boletas consumidas con éxito quedan registradas una sola vez y salen de la cola.
- **SC-003**: Ninguna boleta se pierde cuando falla el registro (sigue en la cola y puede consumirse luego).
- **SC-004**: Un operador completa el ciclo crear evento → comprar → consumir → consultar en menos de 2 minutos
  usando la colección de pruebas.
- **SC-005**: El 100 % de las peticiones sin token válido a las rutas nuevas son rechazadas.
- **SC-006**: Tras el despliegue, los cuatro componentes (productor, consumidor, cola, base de datos) quedan en
  ejecución estable en la instancia durante al menos 30 minutos de uso.

## Assumptions

- El "resumen de compra de la semana 1" es la compra de Exp1 (evento + cantidad → total); no se gestionan
  usuarios ni pagos.
- El consumo es bajo demanda (una boleta por petición), no automático.
- El consumidor usa una base de datos separada en el mismo servidor de base de datos.
- Ambos servicios se publican a través del API Gateway existente; las rutas nuevas las configura el usuario.
- Se acepta perder los datos y los mensajes pendientes en cada despliegue (la base se reinicia).
- La instancia actual se mantiene; se amplía el espacio de intercambio y se limitan los consumos de memoria.
