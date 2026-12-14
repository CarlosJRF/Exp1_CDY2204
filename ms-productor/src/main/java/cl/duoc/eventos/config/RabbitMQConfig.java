package cl.duoc.eventos.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topología de RabbitMQ (igual en el consumidor). La conexión la crea Spring Boot con spring.rabbitmq.*;
 * colas, exchanges y bindings se declaran en el broker al conectar (si ya existen, no cambia nada).
 * Cada cola principal deriva sus mensajes rechazados a su DLQ a través de dlx.exchange (lo hace el broker).
 */
@Configuration
public class RabbitMQConfig {

    // Boletas de compra
    public static final String COLA = "resumenes-compra";
    public static final String EXCHANGE = "compras.exchange";
    public static final String ROUTING_KEY = "compra.resumen";

    // Solicitudes de ticket
    public static final String COLA_TICKETS = "tickets-evento";
    public static final String EXCHANGE_TICKETS = "eventos.exchange";
    public static final String ROUTING_KEY_TICKETS = "evento.ticket";

    // Dead letter: exchange y colas de errores (sin productor ni consumidor en el código)
    public static final String DLX = "dlx.exchange";
    public static final String DLQ_RESUMENES = COLA + ".dlq";
    public static final String DLQ_TICKETS = COLA_TICKETS + ".dlq";

    @Bean
    Queue colaResumenes() {
        return QueueBuilder.durable(COLA).deadLetterExchange(DLX).deadLetterRoutingKey(DLQ_RESUMENES).build();
    }

    @Bean
    DirectExchange exchangeCompras() {
        return new DirectExchange(EXCHANGE);
    }

    @Bean
    Binding bindingResumenes() {
        return BindingBuilder.bind(colaResumenes()).to(exchangeCompras()).with(ROUTING_KEY);
    }

    @Bean
    Queue colaTickets() {
        return QueueBuilder.durable(COLA_TICKETS).deadLetterExchange(DLX).deadLetterRoutingKey(DLQ_TICKETS).build();
    }

    @Bean
    DirectExchange exchangeTickets() {
        return new DirectExchange(EXCHANGE_TICKETS);
    }

    @Bean
    Binding bindingTickets() {
        return BindingBuilder.bind(colaTickets()).to(exchangeTickets()).with(ROUTING_KEY_TICKETS);
    }

    @Bean
    DirectExchange exchangeDlx() {
        return new DirectExchange(DLX);
    }

    @Bean
    Queue dlqResumenes() {
        return QueueBuilder.durable(DLQ_RESUMENES).build();
    }

    @Bean
    Queue dlqTickets() {
        return QueueBuilder.durable(DLQ_TICKETS).build();
    }

    @Bean
    Binding bindingDlqResumenes() {
        return BindingBuilder.bind(dlqResumenes()).to(exchangeDlx()).with(DLQ_RESUMENES);
    }

    @Bean
    Binding bindingDlqTickets() {
        return BindingBuilder.bind(dlqTickets()).to(exchangeDlx()).with(DLQ_TICKETS);
    }

    /** Los mensajes viajan como JSON; RabbitTemplate lo usa automáticamente. */
    @Bean
    JacksonJsonMessageConverter conversorJson() {
        return new JacksonJsonMessageConverter();
    }
}
