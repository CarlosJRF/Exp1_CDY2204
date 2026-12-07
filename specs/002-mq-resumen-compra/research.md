# Research: 002-mq-resumen-compra

## R1. Broker y librería
- **Decision**: RabbitMQ 4 (`rabbitmq:4-management`) + `spring-boot-starter-amqp` (Spring AMQP 4.1.2).
- **Rationale**: es lo que usa el ejemplo del curso; la imagen `management` trae la consola web (15672).
- **Alternatives**: Amazon SQS/MQ (fuera del Learner Lab simple y no pedido); RabbitMQ 3 (sin soporte).

## R2. Conexión
- **Decision**: auto-config de Spring Boot con `spring.rabbitmq.host/port/username/password` desde
  variables de entorno; sin `CachingConnectionFactory` manual.
- **Rationale**: menos código que el ejemplo y misma funcionalidad.

## R3. Conversión de mensajes
- **Decision**: `JacksonJsonMessageConverter` (Jackson 3) como bean en ambos servicios; el productor envía un
  record `ResumenCompra`; el consumidor convierte el cuerpo a su propio record `BoletaMensaje`.
- **Rationale**: `Jackson2JsonMessageConverter` está deprecado en Spring AMQP 4. El header `__TypeId__` apunta
  a la clase del productor, que no existe en el consumidor: el consumidor deserializa el body JSON
  directamente con el `JsonMapper` hacia `BoletaMensaje` (ignora el header).

## R4. Topología
- **Decision**: exchange directo `compras.exchange`, routing key `compra.resumen`, cola durable
  `resumenes-compra`, declarados por `RabbitAdmin` en ambos servicios (declaración idempotente).
- **Rationale**: cualquiera de los dos puede arrancar primero; mensajes persistentes (default de RabbitTemplate).

## R5. Consumo bajo demanda
- **Decision**: `rabbitTemplate.execute(canal -> ...)` con `basicGet(cola, autoAck=false)`; guardar con
  `saveAndFlush`; luego `basicAck`. Si el guardado falla: `basicNack(requeue=true)` → 502. Si el cuerpo no es
  una boleta válida: `basicNack(requeue=false)` (se descarta) → 502. Si el `codigoBoleta` ya existe
  (reentrega tras un ack fallido): no se inserta, se hace ack y se responde **200** con el registro existente.
- **Rationale**: cumple FR-006/FR-007 sin listener; equivalente al `basicGet` del ejemplo pero con ack manual.
- **Alternatives**: `receiveAndConvert` (ack automático antes de guardar: puede perder la boleta);
  `@RabbitListener` (descartado por el usuario).

## R6. Base de datos del consumidor
- **Decision**: BD `compras` en el mismo contenedor, creada por `initdb/01-compras.sql` montado en
  `/docker-entrypoint-initdb.d/` (se ejecuta con volumen vacío, es decir, en cada deploy por `down -v`).
  Tabla vía `ddl-auto=update`.

## R7. Memoria en la EC2
- **Decision**: swap 2 GB (el workflow recrea `/swapfile` si es menor), `JAVA_TOOL_OPTIONS=-Xmx256m
  -XX:MaxMetaspaceSize=128m` en cada app, `mem_limit: 256m` para RabbitMQ (su high watermark relativo se
  calcula sobre el límite del cgroup).

## R8. Seguridad
- **Decision**: el consumidor copia `SecurityConfig` del productor y usa los mismos `JWT_ISSUER_URI` /
  `JWT_AUDIENCE`. RabbitMQ usa usuario `eventos` (variable `RABBITMQ_USER`) y clave del secret
  `RABBITMQ_PASSWORD`; 5672 no se publica, 15672 sí.
