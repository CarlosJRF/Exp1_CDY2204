# Quickstart / validación: 002-mq-resumen-compra

## Pruebas automáticas (sin Azure, BD, S3 ni RabbitMQ)
```bash
(cd ms-productor && ./mvnw test)
(cd ms-consumidor && ./mvnw test)
```

## Local con Docker Compose
```bash
RABBITMQ_PASSWORD=clave-local docker compose up -d --build
docker compose ps        # db, rabbitmq (healthy), productor, consumidor
```
Token: Postman, entorno local (`postman_env_Exp2.local.json`), client credentials de Azure.

| Paso | Petición | Esperado |
|------|----------|----------|
| 1 | `POST :8080/api/eventos` `{"nombre":"Concierto Rock","fecha":"2026-12-15","precio":25000}` | 201 |
| 2 | `POST :8080/api/compras` `{"eventoId":1,"cantidad":2}` | 202, `precioTotal` 50000 |
| 3 | `http://localhost:15672` (usuario `eventos`) → Queues | `resumenes-compra` con 1 mensaje |
| 4 | `POST :8081/api/resumenes/consumir` | 201 con `id` y `fechaRegistro`; cola en 0 |
| 5 | `GET :8081/api/resumenes` | lista con 1 |
| 6 | `POST :8081/api/resumenes/consumir` | 204 |
| 7 | `POST :8080/api/compras` `{"eventoId":999,"cantidad":1}` | 404 |
| 8 | Cualquier ruta nueva sin token | 401 |
| 9 | `docker compose stop rabbitmq` → paso 2 | 502 |

BD: `docker compose exec db psql -U postgres -d compras -c 'select * from resumenes_compra'`.

## EC2 (tras merge a `main`)
Requisitos previos: secret `RABBITMQ_PASSWORD`; Security Group con 8081 y 15672; rutas `/api/compras` y
`/api/resumenes*` en el API Gateway. Repetir la tabla con `baseUrl` del API Gateway (colección
`postman_collection_Exp2.json`) y revisar `free -h` y `sudo docker stats --no-stream`.
