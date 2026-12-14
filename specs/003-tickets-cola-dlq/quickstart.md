# Quickstart / validación: 003-tickets-cola-dlq

## Prerrequisitos
- Docker + compose; `.env` local con `S3_BUCKET` y credenciales temporales del Learner Lab (`AWS_ACCESS_KEY_ID`,
  `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`) para el consumidor.
- Postman con `postman_env_Exp2.local.json` (token de Azure y `rabbitPassword`).

## 1. Pruebas automáticas
```bash
(cd ms-productor && ./mvnw test)
(cd ms-consumidor && ./mvnw test)
```
Esperado: todo en verde (POST/PUT de eventos ahora esperan 202).

## 2. Levantar
```bash
docker compose down            # obligatorio una vez: recrea resumenes-compra con DLX
docker compose up -d --build
docker compose logs -f productor consumidor
```
Consola `http://localhost:15672`: existen `tickets-evento`, `resumenes-compra`, `tickets-evento.dlq`,
`resumenes-compra.dlq`, `eventos.exchange`, `compras.exchange`, `dlx.exchange` (ver `contracts/topologia-colas.md`).
Las colas principales muestran features `DLX` y `DLK`.

## 3. Flujo feliz (Historias 1 y 2)
1. `POST /api/eventos` → 202 con `operacion=CREAR`. Logs: `[TICKETS] Solicitud publicada` (productor) y
   `recibida → evento guardado id=N → PDF generado → subido a S3 → OK` (consumidor).
2. `GET /api/eventos` → aparece el evento (buscar por nombre). `GET /api/eventos/{id}/ticket` → PDF.
3. `PUT /api/eventos/{id}` → 202; luego GET y el PDF muestran los datos nuevos. PUT a id inexistente → 404.
4. `DELETE /api/eventos/{id}` → 204.

## 4. Errores simulados → DLQ (Historia 3)
Carpeta "Simulación de errores → DLQ" de `postman_collection_RabbitMQ.json`: publica los 5 mensajes de
`contracts/mensaje-solicitud-ticket.md` en `eventos.exchange` y lee `tickets-evento.dlq`.
Esperado por cada uno: contador de la DLQ +1, log `RECHAZADO → DLQ: <motivo>`, ningún evento nuevo en
`GET /api/eventos`, y el mensaje leído trae `x-death` con `reason=rejected` y `queue=tickets-evento`.
Caso 6: publicar una boleta inválida en `compras.exchange`, `POST /api/resumenes/consumir` → 502 y la boleta
aparece en `resumenes-compra.dlq`.
Caso extra (S3): levantar el consumidor con `S3_BUCKET` vacío y crear un evento válido → 202, el mensaje va a la
DLQ y el evento NO aparece en el listado (rollback).

## 5. Compras sin regresión
`POST /api/compras` → 202; `POST /api/resumenes/consumir` → 201; `GET /api/resumenes` lo lista.

## 6. EC2
Push a `development` → validar → merge a `main`. Repetir 3–5 por API Gateway (`postman_collection_Exp2.json`) y
seguir los logs por SSH: `cd ~/eventos && sudo docker compose logs -f productor consumidor`.
