# Contrato: mensaje de boleta (RabbitMQ)

| Elemento | Valor |
|----------|-------|
| Exchange | `compras.exchange` (direct, durable) |
| Routing key | `compra.resumen` |
| Cola | `resumenes-compra` (durable, no exclusiva, sin auto-delete) |
| Content-Type | `application/json` |
| Entrega | persistente |
| Body | JSON con los campos de la boleta (ver `data-model.md`), fechas ISO-8601 |

El header `__TypeId__` que agrega el productor es informativo; el consumidor no depende de él.
Un body que no se pueda convertir a boleta (o sin `codigoBoleta`) se considera inválido y se descarta.
