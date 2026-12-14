package cl.duoc.resumenes.listener;

import cl.duoc.resumenes.config.RabbitMQConfig;
import cl.duoc.resumenes.dto.SolicitudTicket;
import cl.duoc.resumenes.model.Evento;
import cl.duoc.resumenes.service.TicketService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/**
 * Punto de entrada por cola: procesa automáticamente cada solicitud de ticket que llega a tickets-evento.
 * Si termina bien, el contenedor confirma (ack). Ante cualquier error se rechaza SIN reencolar y RabbitMQ
 * la deriva por dlx.exchange a tickets-evento.dlq (el código nunca publica en la DLQ).
 * Antes de procesar espera app.tickets.demora-ms (5 s por defecto) para que en la consola se vea el mensaje
 * Unacked y los siguientes acumulados en Ready (prefetch=1): sirve para la demo.
 */
@Component
public class TicketListener {

    private static final Logger log = LoggerFactory.getLogger(TicketListener.class);

    private final TicketService tickets;
    private final JsonMapper json;
    private final long demoraMs;

    public TicketListener(TicketService tickets, JsonMapper json, @Value("${app.tickets.demora-ms:5000}") long demoraMs) {
        this.tickets = tickets;
        this.json = json;
        this.demoraMs = demoraMs;
    }

    @RabbitListener(queues = RabbitMQConfig.COLA_TICKETS)
    public void recibir(Message mensaje) {
        String cuerpo = new String(mensaje.getBody(), StandardCharsets.UTF_8);
        log.info("[TICKETS] Solicitud recibida de {}: {}", RabbitMQConfig.COLA_TICKETS, cuerpo);
        try {
            if (demoraMs > 0) {
                // Fuera de la transacción: no retiene la conexión a la BD mientras espera
                log.info("[TICKETS] Procesando en {} s (mensaje Unacked en la consola)", demoraMs / 1000.0);
                Thread.sleep(demoraMs);
            }
            SolicitudTicket solicitud = json.readValue(mensaje.getBody(), SolicitudTicket.class);
            String error = solicitud == null ? "mensaje vacío" : solicitud.error();
            if (error != null) {
                throw new IllegalArgumentException("solicitud inválida: " + error);
            }
            Evento evento = tickets.procesar(solicitud);
            log.info("[TICKETS] OK: {} del evento id={} completada (ack)", solicitud.operacion(), evento.getId());
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("[TICKETS] RECHAZADO → DLQ {}: {}", RabbitMQConfig.DLQ_TICKETS, e.getMessage());
            throw new AmqpRejectAndDontRequeueException("Solicitud de ticket rechazada: " + e.getMessage(), e);
        }
    }
}
