# Contrato: ms-productor — `POST /api/compras`

Puerto 8080 (API Gateway: `{baseUrl}/api/compras`). Requiere `Authorization: Bearer <JWT Azure>`.

**Request**
```json
{"eventoId": 1, "cantidad": 2}
```

**202 Accepted** (boleta publicada en `resumenes-compra`)
```json
{
  "codigoBoleta": "3f1c...-uuid",
  "eventoId": 1,
  "evento": "Concierto Rock",
  "fechaEvento": "2026-12-15",
  "cantidad": 2,
  "precioUnitario": 25000.00,
  "precioTotal": 50000.00,
  "fechaCompra": "2026-12-07T15:30:00"
}
```

| Código | Caso |
|--------|------|
| 202 | Boleta publicada |
| 400 | Body inválido (`eventoId` nulo, `cantidad` < 1, JSON mal formado) |
| 401 | Sin token / token inválido (`WWW-Authenticate: Bearer`) |
| 404 | Evento inexistente |
| 502 | RabbitMQ no disponible |
