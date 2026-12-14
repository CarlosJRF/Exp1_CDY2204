# Research: 003-tickets-cola-dlq

## R1. Mecanismo de la DLQ
- **Decision**: dead-lettering nativo de RabbitMQ. Las colas principales se declaran con
  `x-dead-letter-exchange=dlx.exchange` y `x-dead-letter-routing-key=<cola>.dlq`
  (`QueueBuilder.durable(..).deadLetterExchange(..).deadLetterRoutingKey(..)`). Un `basicReject`/`basicNack`
  con `requeue=false` hace que el broker mueva el mensaje a la DLQ y le agregue el header `x-death`
  (reason `rejected`, queue, time, count, exchange, routing-keys).
- **Rationale**: es lo que pide la instrucción ("se alimenta de los errores que detecta RabbitMQ"): el código no
  publica en la DLQ.
- **Alternatives**: `RepublishMessageRecoverer` de Spring (publica el código, agrega stacktrace) — contradice
  "sin productor"; policies del broker (`rabbitmqctl set_policy`) — configuración fuera del código y del deploy.

## R2. Un solo DLX con dos DLQ
- **Decision**: exchange directo `dlx.exchange` con `tickets-evento.dlq` y `resumenes-compra.dlq` enlazadas por
  routing key igual a su nombre.
- **Rationale**: una DLQ por cola principal permite auditar cada flujo por separado con un único exchange.

## R3. Redeclaración de `resumenes-compra`
- **Decision**: ambos `RabbitMQConfig` declaran la cola con los mismos argumentos. Si existe sin argumentos, el
  broker responde `PRECONDITION_FAILED`; en la EC2 no pasa porque `down -v` recrea el contenedor de RabbitMQ (sin
  volumen). En local: `docker compose down` antes de levantar.
- **Rationale**: evita código de migración de colas.

## R4. Consumo automático
- **Decision**: `@RabbitListener(queues = "tickets-evento")` en `TicketListener`, recibiendo
  `org.springframework.amqp.core.Message` (bytes) y convirtiendo con el `JsonMapper` de Spring Boot hacia
  `SolicitudTicket` (mismo criterio que `ResumenCompraService.leer`, sin depender del header `__TypeId__`).
  Properties: `spring.rabbitmq.listener.simple.acknowledge-mode=auto`,
  `spring.rabbitmq.listener.simple.default-requeue-rejected=false`, `prefetch=1`.
- Cualquier error se registra en el log y se relanza como `AmqpRejectAndDontRequeueException` → el contenedor
  hace `basicReject(requeue=false)` → DLQ. Sin error, el contenedor hace ack.
- **Rationale**: elegido por el usuario. `default-requeue-rejected=false` garantiza que ninguna excepción
  inesperada cause un bucle de reentregas. Sin reintentos (`retry.enabled` queda en false, default).
- **Alternatives**: `basicGet` bajo demanda (descartado por el usuario).
- **Refinamiento (2026-12-14)**: tras compararlo con el ejemplo del curso (`msrabbitmq`), el listener espera
  `app.tickets.demora-ms` (default 5000, `TICKETS_DEMORA_MS`) antes de procesar, fuera de la transacción, para que
  en la consola se vea el mensaje Unacked y los demás acumulados en Ready. Se descartaron los endpoints para
  pausar/reanudar el listener, el ack manual y el error forzado por contenido.

## R5. Transacción BD + PDF + S3
- **Decision**: `TicketService.procesar(SolicitudTicket)` con `@Transactional`: `saveAndFlush` (obtiene el id) →
  genera PDF en memoria → `putObject`. Si el PDF o S3 lanzan excepción, rollback y el listener rechaza.
  S3 va al final para que un fallo de BD no deje archivos; si el commit fallara tras subir quedaría un PDF
  huérfano (deuda técnica registrada).
- **Rationale**: mismo patrón que el `EventoService` actual; cumple FR-009 / SC-003.

## R6. Una sola BD
- **Decision**: consumidor con `DB_URL=jdbc:postgresql://db:5432/eventos`; entidad `Evento` copiada en
  `cl.duoc.resumenes.model` con mapeo idéntico (tabla `eventos`, id `IDENTITY`). Se elimina `initdb/` y su montaje.
  Ambos servicios usan `ddl-auto=update`; como las entidades son idénticas no hay conflicto.
- **Rationale**: decisión del usuario; evita dos datasources.

## R7. Publicación en el productor
- **Decision**: `EventoService` recibe `RabbitTemplate` y publica `SolicitudTicket` (`convertAndSend` con el
  `JacksonJsonMessageConverter` existente); `AmqpException` → 502. No se crea una clase nueva.
- **Rationale**: la constitución exige un único service publicador de tickets; agregar `TicketPublisher` sería
  una capa extra sin necesidad.
- `TicketPdfService` queda con `descargar` y `borrar`; se elimina PDFBox del `pom.xml` del productor.

## R8. Validación del mensaje en el consumidor
- **Decision**: `SolicitudTicket.error()` devuelve el motivo (o `null` si es válida): operación distinta de
  CREAR/ACTUALIZAR, `nombre` vacío, `fecha` nula, `precio` nulo o negativo, `eventoId` nulo en ACTUALIZAR.
  JSON malformado o tipos incorrectos → `JacksonException`. ACTUALIZAR de un id inexistente → error en el service.
- **Rationale**: el mensaje puede llegar sin pasar por el productor (Postman), así que el consumidor revalida.

## R9. Logs
- **Decision**: SLF4J (`LoggerFactory.getLogger`) con nivel INFO para cada paso y WARN para el rechazo a DLQ,
  con prefijos legibles: `[TICKETS]`, `[COMPRAS]`, `[RESUMENES]`. Formato por defecto de Spring Boot.
- **Rationale**: visibles con `docker compose logs -f productor consumidor`; sin dependencias nuevas.

## R10. Memoria
- **Decision**: se mantienen `-Xmx256m` en ambos servicios; el consumidor suma el SDK S3 y PDFBox (~mismos
  requerimientos que el productor actual, que pierde PDFBox). La t3.large tiene margen de sobra.
