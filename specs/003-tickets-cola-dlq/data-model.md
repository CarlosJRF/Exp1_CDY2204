# Data Model: 003-tickets-cola-dlq

## BD `eventos` (única, PostgreSQL 16)

### Tabla `eventos` (sin cambios de esquema)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `id` | bigint, identity | PK, lo asigna la BD al crear (ahora en el consumidor) |
| `nombre` | varchar | no vacío |
| `fecha` | date | obligatorio |
| `precio` | numeric | obligatorio, ≥ 0 |

Entidad JPA `Evento` en ambos servicios (`cl.duoc.eventos.model` y `cl.duoc.resumenes.model`), mapeo idéntico.
- Escribe: consumidor (crear/actualizar), productor (eliminar).
- Lee: productor (GET, compras, descarga).

### Tabla `resumenes_compra` (se mueve desde la BD `compras`, mismo esquema)

Sin cambios en la entidad `ResumenCompra` ni en sus reglas (`codigoBoleta` único).

## Mensaje `SolicitudTicket` (cola `tickets-evento`)

| Campo | Tipo JSON | CREAR | ACTUALIZAR |
|-------|-----------|-------|------------|
| `operacion` | `"CREAR"` \| `"ACTUALIZAR"` | obligatorio | obligatorio |
| `eventoId` | number \| null | null (lo ignora) | obligatorio, evento existente |
| `nombre` | string | no vacío | no vacío |
| `fecha` | string `YYYY-MM-DD` | obligatorio | obligatorio |
| `precio` | number | ≥ 0 | ≥ 0 |
| `solicitadoEn` | string ISO-8601 | informativo | informativo |

Record en ambos servicios (`dto/SolicitudTicket`); en el consumidor con `error()` (motivo de invalidez o `null`).

## Ticket PDF (S3)

Clave `evento{id}/ticket.pdf`, `application/pdf`. Lo sube/sobrescribe el consumidor; lo descarga y borra el productor.

## Ciclo de vida de una solicitud

```text
publicada (tickets-evento) ──listener──▶ procesando
   procesando ──ok──▶ ack (sale de la cola) · evento en BD · PDF en S3
   procesando ──error──▶ rollback · reject(requeue=false) ──broker──▶ tickets-evento.dlq (+ x-death)
```

## Boleta (cola `resumenes-compra`)

Sin cambios; una boleta inválida pasa de "descartada" a `resumenes-compra.dlq`.
