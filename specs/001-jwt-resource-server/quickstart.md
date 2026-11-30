# Quickstart: validar la feature 001-jwt-resource-server

## Prerrequisitos

- Java 21 y Maven wrapper; Docker (para la prueba local completa).
- `postman_env_Exp2.local.json` con `clientSecret` (ignorado por git) y Postman CLI.
- Para la EC2: GitHub Variables `JWT_ISSUER_URI` y `JWT_AUDIENCE` opcionales (si no existen se usan los defaults).

## 1. Pruebas automatizadas (sin IDaaS, sin BD, sin S3)

```bash
./mvnw -q test
```

Esperado: pasan los casos sin token (401), token expirado (401), otro emisor (401), otra audiencia (401),
firma de otra clave (401), ruta inexistente (401), token válido (200) y 404 con token válido conservando el
cuerpo de error. → SC-003

## 2. Local con docker compose

```bash
docker compose up -d --build
curl -i http://localhost:8080/api/eventos                       # 401 + WWW-Authenticate: Bearer
postman collection run postman_collection.json -e postman_env_Exp2.local.json   # todo pasa
```

## 3. EC2 (tras merge a `Exp2` y despliegue)

```bash
# Acceso directo sin token: las 6 rutas → 401   (SC-001)
for r in "GET /api/eventos" "GET /api/eventos/1" "POST /api/eventos" "PUT /api/eventos/1" \
         "DELETE /api/eventos/1" "GET /api/eventos/1/ticket"; do
  set -- $r; curl -s -o /dev/null -w "$1 $2 → %{http_code}\n" -X $1 http://<EC2_HOST>:8080$2
done

# A través del API Gateway con token de Azure: 0 assertions fallidas   (SC-002)
postman collection run postman_collection_Exp2.json -e postman_env_Exp2.local.json
```

## 4. Sin secretos en el repo   (SC-004)

```bash
git grep -nE "client_secret=|clientSecret\"\s*:\s*\"[^\"]+" -- . ':!*.local.json'   # sin resultados
```

## 5. Configuración por entorno   (SC-005)

Desplegar con `JWT_AUDIENCE` distinto → la colección falla con 401 desde la EC2 directa;
restaurar → vuelve a pasar. Sin recompilar.
