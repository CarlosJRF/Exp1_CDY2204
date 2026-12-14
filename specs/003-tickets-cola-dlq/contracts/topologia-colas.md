# Contrato: topología de RabbitMQ (declarada igual por ambos servicios)

| Exchange | Tipo | Uso |
|----------|------|-----|
| `eventos.exchange` | direct, durable | solicitudes de ticket (productor) |
| `compras.exchange` | direct, durable | boletas de compra (productor, sin cambios) |
| `dlx.exchange` | direct, durable | dead-lettering; solo lo usa el broker |

| Cola | Binding | Argumentos | Productor | Consumidor |
|------|---------|------------|-----------|------------|
| `tickets-evento` | `eventos.exchange` / `evento.ticket` | `x-dead-letter-exchange=dlx.exchange`, `x-dead-letter-routing-key=tickets-evento.dlq` | ms-productor (POST/PUT) | ms-consumidor (`TicketListener`, automático) |
| `resumenes-compra` | `compras.exchange` / `compra.resumen` | `x-dead-letter-exchange=dlx.exchange`, `x-dead-letter-routing-key=resumenes-compra.dlq` | ms-productor (`POST /api/compras`) | ms-consumidor (`POST /api/resumenes/consumir`) |
| `tickets-evento.dlq` | `dlx.exchange` / `tickets-evento.dlq` | — | ninguno (broker) | ninguno (auditoría) |
| `resumenes-compra.dlq` | `dlx.exchange` / `resumenes-compra.dlq` | — | ninguno (broker) | ninguno (auditoría) |

Todas las colas: durables, no exclusivas, sin auto-delete. Mensajes persistentes, `application/json`.

## Cuándo un mensaje va a la DLQ

| Cola | Motivo |
|------|--------|
| `tickets-evento` | JSON malformado; operación desconocida; falta nombre/fecha/precio; precio < 0; ACTUALIZAR sin id o con id inexistente; error de BD, del PDF o de S3 |
| `resumenes-compra` | boleta inválida (JSON malformado o datos incompletos) al consumir. Un error de BD sigue devolviendo la boleta a la cola (no va a la DLQ) |

## Header `x-death` (agregado por el broker)

`reason=rejected`, `queue=<cola de origen>`, `exchange`, `routing-keys`, `time`, `count`. Se lee con
`POST /api/queues/%2F/<dlq>/get` (`ackmode=ack_requeue_true` para no sacarlo de la DLQ).
