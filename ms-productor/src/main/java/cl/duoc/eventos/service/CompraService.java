package cl.duoc.eventos.service;

import cl.duoc.eventos.config.RabbitMQConfig;
import cl.duoc.eventos.dto.CompraRequest;
import cl.duoc.eventos.dto.ResumenCompra;
import cl.duoc.eventos.model.Evento;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Arma la boleta de una compra y la publica en RabbitMQ. Única clase del productor que toca la cola. */
@Service
public class CompraService {

    private static final Logger log = LoggerFactory.getLogger(CompraService.class);

    private final EventoService eventos;
    private final RabbitTemplate rabbit;

    public CompraService(EventoService eventos, RabbitTemplate rabbit) {
        this.eventos = eventos;
        this.rabbit = rabbit;
    }

    public ResumenCompra comprar(CompraRequest request) {
        Evento evento = eventos.buscar(request.eventoId()); // 404 si no existe
        BigDecimal total = evento.getPrecio().multiply(BigDecimal.valueOf(request.cantidad()));
        ResumenCompra boleta = new ResumenCompra(UUID.randomUUID().toString(), evento.getId(), evento.getNombre(),
                evento.getFecha(), request.cantidad(), evento.getPrecio(), total, LocalDateTime.now());
        try {
            rabbit.convertAndSend(RabbitMQConfig.EXCHANGE, RabbitMQConfig.ROUTING_KEY, boleta);
        } catch (AmqpException e) {
            log.warn("[COMPRAS] No se pudo publicar la boleta {}: {}", boleta.codigoBoleta(), e.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No se pudo publicar la boleta en la cola", e);
        }
        log.info("[COMPRAS] Boleta {} publicada en {} (evento={}, cantidad={}, total={})", boleta.codigoBoleta(),
                RabbitMQConfig.COLA, evento.getId(), request.cantidad(), total);
        return boleta;
    }
}
