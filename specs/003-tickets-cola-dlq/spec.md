# Feature Specification: Generación de tickets por cola con cola de errores (DLQ)

**Feature Branch**: `development`

**Created**: 2026-12-13

**Status**: Draft

**Input**: User description: "Configurar RabbitMQ en docker compose. Crear al menos 2 colas: la principal (con
productor y consumidor) y una DLQ (cola de errores, sin productor ni consumidor, alimentada por los errores que
detecta RabbitMQ, como registro para auditar fallos). Cada vez que se deba generar un ticket de evento, la
solicitud se almacena en una cola; desde ahí se consume para generar y guardar el archivo en S3 y guardar la
información en la base de datos. Si algo falla, el mensaje va a la DLQ. Productores y consumidores son
componentes distintos. Provocar errores simulados para demostrar la DLQ. Agregar mensajes de consola para ver
cada paso desde la EC2." (Detalle técnico acordado: ver plan aprobado y constitución 3.0.0.)

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Crear un evento y obtener su ticket a través de la cola (Priority: P1)

Un cliente autenticado registra un evento (nombre, fecha, precio). El servicio productor valida los datos, deja
la solicitud de ticket en la cola principal y responde de inmediato que la solicitud fue aceptada. El servicio
consumidor la toma automáticamente, registra el evento, genera el ticket PDF y lo guarda en el almacenamiento
de archivos. Después, el cliente ve el evento en el listado y puede descargar su ticket.

**Why this priority**: es el requisito central: toda generación de ticket pasa por la cola y la procesa un
componente distinto del que la recibe.

**Independent Test**: enviar un evento válido, comprobar la respuesta "aceptada", ver en los logs del consumidor
los pasos del procesamiento, encontrar el evento en el listado por su nombre y descargar el PDF.

**Acceptance Scenarios**:

1. **Given** datos válidos, **When** se crea un evento, **Then** se responde 202 con la solicitud publicada, y en
   pocos segundos el evento aparece en el listado y su ticket se puede descargar.
2. **Given** datos inválidos (sin nombre, sin fecha o precio negativo), **When** se crea un evento, **Then** se
   responde 400 y no se publica nada en la cola.
3. **Given** el servicio de colas caído, **When** se crea un evento, **Then** se responde 502 y no se registra nada.

---

### User Story 2 - Actualizar un evento y regenerar su ticket por la cola (Priority: P1)

Un cliente autenticado modifica un evento existente. El productor comprueba que el evento existe, publica una
solicitud de actualización y responde "aceptada". El consumidor actualiza el evento y regenera el ticket,
reemplazando el anterior.

**Why this priority**: la actualización también genera un ticket, por lo que debe pasar por la cola.

**Independent Test**: actualizar un evento, esperar unos segundos, consultar el evento y descargar el ticket
para verificar los nuevos datos.

**Acceptance Scenarios**:

1. **Given** un evento existente, **When** se actualiza con datos válidos, **Then** se responde 202 y en pocos
   segundos el evento y su ticket muestran los nuevos datos.
2. **Given** un evento inexistente, **When** se intenta actualizar, **Then** se responde 404 y no se publica nada.
3. **Given** datos inválidos, **When** se intenta actualizar, **Then** se responde 400 y no se publica nada.

---

### User Story 3 - Los mensajes fallidos quedan registrados en la DLQ (Priority: P1)

Un operador publica a mano, desde la colección de pruebas (API de gestión del servicio de colas), mensajes
inválidos en la cola principal de tickets. El consumidor no puede procesarlos, los rechaza y el servicio de colas
los deriva a la cola de errores (DLQ), donde quedan disponibles para auditoría junto con el motivo, la cola de
origen y la fecha del rechazo. Lo mismo ocurre con las boletas de compra inválidas en la cola de resúmenes.

**Why this priority**: es el requisito de demostración de la evaluación (la DLQ debe probarse con errores
simulados).

**Independent Test**: publicar cada mensaje inválido de la colección, verificar que el contador de la DLQ sube
en uno, leer el mensaje desde la DLQ con su información de rechazo y comprobar que no quedó ningún evento ni
archivo nuevo.

**Acceptance Scenarios**:

1. **Given** un mensaje que no es JSON válido, **When** se publica en la cola de tickets, **Then** termina en la
   DLQ de tickets y no se registra ningún evento.
2. **Given** un mensaje sin nombre o con precio negativo, **When** se publica, **Then** termina en la DLQ de
   tickets y no se registra ningún evento.
3. **Given** una solicitud de actualización de un evento inexistente, **When** se publica, **Then** termina en la
   DLQ de tickets.
4. **Given** un evento cuyo nombre tiene caracteres que el generador de PDF no soporta (p. ej. emoji),
   **When** se procesa, **Then** el PDF falla, el evento NO queda registrado y el mensaje termina en la DLQ.
5. **Given** el almacenamiento de archivos no disponible o no configurado, **When** se procesa una solicitud
   válida, **Then** el evento NO queda registrado y el mensaje termina en la DLQ.
6. **Given** una boleta inválida en la cola de resúmenes, **When** se consume, **Then** se responde 502 y la
   boleta termina en la DLQ de resúmenes (ya no se pierde).
7. **Given** mensajes en una DLQ, **When** ningún operador los lee, **Then** permanecen ahí: ningún servicio
   publica ni consume en la DLQ.

---

### User Story 4 - Seguir cada paso en la consola del servidor (Priority: P2)

Un operador conectado a la instancia ve en los logs de cada servicio una línea por paso: solicitud publicada,
mensaje recibido, evento guardado, PDF generado, archivo subido, confirmación y rechazo hacia la DLQ con su motivo.

**Why this priority**: facilita la demostración y el diagnóstico, pero el flujo funciona sin ella.

**Independent Test**: con los logs abiertos, crear un evento válido y publicar uno inválido; comprobar que cada
paso aparece en orden.

**Acceptance Scenarios**:

1. **Given** los logs abiertos, **When** se crea un evento válido, **Then** se ven la publicación (productor) y
   recepción, guardado, PDF, subida y confirmación (consumidor).
2. **Given** los logs abiertos, **When** un mensaje falla, **Then** se ve una línea de rechazo hacia la DLQ con el motivo.

---

### User Story 5 - Acceso protegido sin cambios (Priority: P1)

Todas las rutas de ambos servicios siguen exigiendo un token válido del proveedor de identidad.

**Why this priority**: requisito de seguridad vigente.

**Independent Test**: crear o actualizar un evento sin token o con token inválido.

**Acceptance Scenarios**:

1. **Given** una petición sin token o con token inválido, **When** se envía, **Then** se responde 401 y no se
   publica nada en la cola.

### Edge Cases

- El evento se elimina después de publicar su actualización y antes de procesarla: la solicitud termina en la DLQ.
- Se publican dos actualizaciones seguidas del mismo evento: se procesan en orden de llegada; gana la última.
- Un error transitorio (almacenamiento caído un instante) también envía el mensaje a la DLQ: no hay reintentos;
  se reenvía repitiendo la operación.
- El archivo se sube pero el registro del evento no se confirma: puede quedar un PDF huérfano (deuda técnica aceptada).
- Tras un despliegue se reinician la base de datos y el servicio de colas: se pierden los eventos y los mensajes
  de las colas y DLQ (aceptado).
- El cliente no recibe el id del evento al crearlo: lo obtiene buscando por nombre en el listado.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: El servicio de colas MUST levantarse con el mismo archivo de orquestación que los servicios, con
  una consola de administración protegida por usuario y clave no versionados.
- **FR-002**: MUST existir una cola principal de solicitudes de ticket con su exchange y routing key, donde
  publica el productor y lee el consumidor.
- **FR-003**: MUST existir una DLQ de tickets, alimentada solo por el servicio de colas cuando un mensaje de la
  cola principal es rechazado; ningún servicio MUST publicar ni consumir en ella.
- **FR-004**: La cola de boletas de compra MUST derivar sus mensajes rechazados a su propia DLQ de resúmenes.
- **FR-005**: Crear un evento MUST validar los datos (nombre, fecha, precio ≥ 0), publicar una solicitud
  "crear" con esos datos y la fecha de solicitud, y responder 202 con la solicitud; el productor MUST NOT
  registrar el evento ni generar el PDF.
- **FR-006**: Actualizar un evento MUST responder 404 si no existe; si existe, publicar una solicitud
  "actualizar" con el id y los nuevos datos y responder 202.
- **FR-007**: Crear y actualizar MUST responder 400 ante datos inválidos y 502 si la cola no acepta el mensaje;
  en ambos casos no se publica nada.
- **FR-008**: El consumidor MUST procesar automáticamente cada solicitud apenas llega: "crear" registra el
  evento, genera su ticket PDF y lo sube con la clave `evento{id}/ticket.pdf`; "actualizar" modifica el evento
  y regenera (sobrescribe) el ticket.
- **FR-009**: Registrar, generar y subir MUST ser una sola operación: si cualquier paso falla o el mensaje es
  inválido (formato, campos obligatorios, precio negativo, operación desconocida, evento inexistente), el
  registro MUST revertirse y el mensaje MUST rechazarse sin reintento, terminando en la DLQ.
- **FR-010**: Un mensaje procesado con éxito MUST confirmarse y salir de la cola principal.
- **FR-011**: Los mensajes en una DLQ MUST conservar el contenido original y la información de rechazo (motivo,
  cola de origen, fecha, cantidad de rechazos) consultable desde la consola de administración.
- **FR-012**: Eliminar un evento y descargar su ticket MUST seguir funcionando como hasta ahora (síncronos en el
  productor: 204/404/502 y 200/404/502).
- **FR-013**: El flujo de compras y resúmenes MUST seguir funcionando igual, salvo que las boletas inválidas ahora
  terminan en la DLQ de resúmenes.
- **FR-014**: Ambos servicios MUST compartir una sola base de datos de eventos (incluida la tabla de resúmenes);
  la base de datos separada de compras se elimina.
- **FR-015**: Cada paso del flujo (publicación, recepción, registro, PDF, subida, confirmación, rechazo a DLQ con
  motivo, consumo de boletas) MUST dejar una línea en la consola del servicio correspondiente.
- **FR-016**: Todas las rutas MUST seguir exigiendo un token válido (401 en caso contrario).
- **FR-017**: La colección de pruebas de la cola MUST incluir los mensajes inválidos de la Historia 3 y la lectura
  de las DLQ; las colecciones de la API MUST esperar 202 en crear/actualizar y localizar el evento por nombre.
- **FR-018**: No se agregan endpoints, rutas del gateway, puertos ni reintentos.

### Key Entities

- **Solicitud de ticket**: mensaje en tránsito; operación (crear/actualizar), id del evento (solo actualizar),
  nombre, fecha, precio y fecha de solicitud.
- **Evento**: entidad existente (nombre, fecha, precio); ahora la registra/actualiza el consumidor.
- **Ticket PDF**: archivo por evento en el almacenamiento, con la clave `evento{id}/ticket.pdf`.
- **Mensaje en DLQ**: copia del mensaje rechazado más la información de rechazo que agrega el servicio de colas.
- **Boleta / Resumen de compra**: entidades existentes; la tabla de resúmenes pasa a la base de eventos.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: El 100 % de las solicitudes válidas aceptadas producen, en menos de 10 segundos, el evento
  registrado y su ticket descargable.
- **SC-002**: El 100 % de los mensajes inválidos o fallidos terminan en la DLQ correspondiente (ninguno se pierde
  ni queda bloqueando la cola principal).
- **SC-003**: Ningún mensaje fallido deja un evento registrado a medias.
- **SC-004**: Un operador demuestra los 6 casos de error de la Historia 3 en menos de 5 minutos con la colección
  de pruebas.
- **SC-005**: Cada paso del flujo es identificable en los logs sin abrir el código.
- **SC-006**: El 100 % de las peticiones sin token válido son rechazadas.
- **SC-007**: Tras el despliegue, productor, consumidor, cola y base de datos quedan estables al menos 30 minutos de uso.

## Assumptions

- El consumidor de tickets vive en el servicio consumidor existente (no se crea un tercer servicio).
- El procesamiento es automático (no bajo demanda); las boletas de compra siguen consumiéndose bajo demanda.
- Los errores se simulan publicando mensajes inválidos a mano; no se agrega código de simulación.
- Sin reintentos: el primer fallo deriva el mensaje a la DLQ.
- Se acepta que el despliegue reinicie la base de datos y las colas (incluidas las DLQ).
- Se mantiene la instancia actual; la memoria adicional del consumidor (PDF y almacenamiento) cabe en los límites vigentes.
