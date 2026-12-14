# Contrato: mensaje `SolicitudTicket` (RabbitMQ)

| Elemento | Valor |
|----------|-------|
| Exchange / routing key | `eventos.exchange` / `evento.ticket` |
| Cola | `tickets-evento` (DLX → `tickets-evento.dlq`) |
| Content-Type | `application/json`, persistente |
| Body | ver `data-model.md` |

El header `__TypeId__` del productor es informativo; el consumidor deserializa el body con su propio record.

## Ejemplos válidos

```json
{"operacion":"CREAR","nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000,"solicitadoEn":"2026-12-13T10:15:30"}
{"operacion":"ACTUALIZAR","eventoId":1,"nombre":"Concierto Rock","fecha":"2026-12-20","precio":30000,"solicitadoEn":"2026-12-13T10:16:02"}
```

## Ejemplos inválidos (errores simulados → DLQ)

| # | Body | Falla en |
|---|------|----------|
| 1 | `esto no es json` | lectura del JSON |
| 2 | `{"operacion":"CREAR","fecha":"2026-12-15","precio":1000}` | validación (sin nombre) |
| 3 | `{"operacion":"CREAR","nombre":"X","fecha":"2026-12-15","precio":-5}` | validación (precio negativo) |
| 4 | `{"operacion":"ACTUALIZAR","eventoId":999999,"nombre":"X","fecha":"2026-12-15","precio":1000}` | evento inexistente |
| 5 | `{"operacion":"CREAR","nombre":"Fiesta 🎉","fecha":"2026-12-15","precio":1000}` | generación del PDF (WinAnsi); BD revertida |

Además: con `S3_BUCKET` vacío o S3 caído, una solicitud válida falla al subir y va a la DLQ.

## Respuesta del consumidor

No hay respuesta HTTP: éxito = ack + log `OK`; fallo = reject sin requeue + log `RECHAZADO → DLQ: <motivo>`.
