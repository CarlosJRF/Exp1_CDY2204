# Contrato: ms-consumidor — `/api/resumenes`

Puerto 8081 (API Gateway: `{baseUrl}/api/resumenes`). Todas las rutas requieren `Authorization: Bearer <JWT Azure>`
(401 en caso contrario).

## `POST /api/resumenes/consumir` (sin body)

Extrae UNA boleta de la cola y la registra.

| Código | Caso | Body |
|--------|------|------|
| 201 | Boleta registrada | ResumenCompra |
| 200 | La boleta ya estaba registrada (reentrega); se retiró de la cola | ResumenCompra existente |
| 204 | Cola vacía | — |
| 502 | RabbitMQ caído, BD caída (la boleta vuelve a la cola) o mensaje inválido (se descarta) | error |

**ResumenCompra**
```json
{
  "id": 1,
  "codigoBoleta": "3f1c...-uuid",
  "eventoId": 1,
  "evento": "Concierto Rock",
  "fechaEvento": "2026-12-15",
  "cantidad": 2,
  "precioUnitario": 25000.00,
  "precioTotal": 50000.00,
  "fechaCompra": "2026-12-07T15:30:00",
  "fechaRegistro": "2026-12-07T15:31:10"
}
```

## `GET /api/resumenes`
200 con la lista de ResumenCompra (orden por id).

## `GET /api/resumenes/{id}`
200 con el ResumenCompra / 404 si no existe.
