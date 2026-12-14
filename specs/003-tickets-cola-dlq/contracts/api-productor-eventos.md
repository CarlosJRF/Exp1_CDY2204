# Contrato: API de eventos del productor (cambios)

Todas las rutas exigen `Authorization: Bearer <JWT de Azure>` → 401 sin token o con token inválido.

| Método | Ruta | Antes | Ahora |
|--------|------|-------|-------|
| GET | `/api/eventos` | 200 | 200 (sin cambios) |
| GET | `/api/eventos/{id}` | 200 / 404 | 200 / 404 (sin cambios) |
| POST | `/api/eventos` | 201 / 400 / 502 | **202** / 400 / 502 |
| PUT | `/api/eventos/{id}` | 200 / 400 / 404 / 502 | **202** / 400 / 404 / 502 |
| DELETE | `/api/eventos/{id}` | 204 / 404 / 502 | sin cambios |
| GET | `/api/eventos/{id}/ticket` | 200 / 404 / 502 | sin cambios (404 también si el ticket aún no se procesa) |

## POST `/api/eventos`

Body: `{"nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000}`

202 (solicitud publicada; el evento todavía no existe en BD):

```json
{"operacion":"CREAR","eventoId":null,"nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000,
 "solicitadoEn":"2026-12-13T10:15:30"}
```

400: body inválido (no se publica). 502: RabbitMQ no aceptó el mensaje.

## PUT `/api/eventos/{id}`

Mismo body. 404 si el evento no existe (no se publica). 202:

```json
{"operacion":"ACTUALIZAR","eventoId":1,"nombre":"Concierto Rock","fecha":"2026-12-20","precio":30000,
 "solicitadoEn":"2026-12-13T10:16:02"}
```

Los cambios se ven en GET y en el PDF cuando el consumidor procesa la solicitud.
