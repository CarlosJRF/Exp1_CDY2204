package cl.duoc.eventos.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topología de RabbitMQ para las boletas de compra. La conexión la crea Spring Boot con spring.rabbitmq.*;
 * cola, exchange y binding se declaran en el broker al conectar (si ya existen, no cambia nada).
 */
@Configuration
public class RabbitMQConfig {

    public static final String COLA = "resumenes-compra";
    public static final String EXCHANGE = "compras.exchange";
    public static final String ROUTING_KEY = "compra.resumen";

    @Bean
    Queue colaResumenes() {
        return new Queue(COLA, true); // durable: sobrevive a un reinicio del broker
    }

    @Bean
    DirectExchange exchangeCompras() {
        return new DirectExchange(EXCHANGE);
    }

    @Bean
    Binding bindingResumenes(Queue colaResumenes, DirectExchange exchangeCompras) {
        return BindingBuilder.bind(colaResumenes).to(exchangeCompras).with(ROUTING_KEY);
    }

    /** Las boletas viajan como JSON; RabbitTemplate lo usa automáticamente. */
    @Bean
    JacksonJsonMessageConverter conversorJson() {
        return new JacksonJsonMessageConverter();
    }
}
