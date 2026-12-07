# Data Model: 002-mq-resumen-compra

## CompraRequest (productor, body de `POST /api/compras`)

| Campo | Tipo | Validación |
|-------|------|-----------|
| eventoId | Long | `@NotNull` |
| cantidad | int | `@Min(1)` |

## Boleta — `ResumenCompra` (productor) / `BoletaMensaje` (consumidor)

Mensaje JSON en la cola `resumenes-compra` y respuesta 202 del productor. No se persiste en el productor.

| Campo | Tipo | Origen |
|-------|------|--------|
| codigoBoleta | String (UUID) | generado |
| eventoId | Long | request |
| evento | String | `Evento.nombre` |
| fechaEvento | LocalDate | `Evento.fecha` |
| cantidad | int | request |
| precioUnitario | BigDecimal | `Evento.precio` |
| precioTotal | BigDecimal | precioUnitario × cantidad |
| fechaCompra | LocalDateTime | ahora |

## ResumenCompra (consumidor, entidad JPA, tabla `resumenes_compra`, BD `compras`)

| Columna | Tipo | Restricción |
|---------|------|------------|
| id | bigint | PK identity |
| codigo_boleta | varchar | NOT NULL, UNIQUE |
| evento_id | bigint | NOT NULL (sin FK: otra BD) |
| evento | varchar | NOT NULL |
| fecha_evento | date | NOT NULL |
| cantidad | int | NOT NULL |
| precio_unitario | numeric | NOT NULL |
| precio_total | numeric | NOT NULL |
| fecha_compra | timestamp | NOT NULL |
| fecha_registro | timestamp | NOT NULL, momento del consumo |

## Ciclo de vida de una boleta

`publicada (en cola, unacked=0)` → `entregada por basicGet (unacked)` →
- guardada → **ack** → fuera de la cola;
- error al guardar → **nack requeue** → vuelve a la cola;
- cuerpo inválido → **nack sin requeue** → descartada;
- código ya registrado → **ack** sin insertar.
