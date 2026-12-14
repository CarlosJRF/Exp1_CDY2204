package cl.duoc.eventos.service;

import cl.duoc.eventos.config.RabbitMQConfig;
import cl.duoc.eventos.dto.SolicitudTicket;
import cl.duoc.eventos.model.Evento;
import cl.duoc.eventos.repository.EventoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Eventos. Crear y actualizar NO escriben en BD: publican una solicitud de ticket en la cola tickets-evento
 * y el consumidor guarda el evento, genera el PDF y lo sube a S3. Es la única clase que publica solicitudes de ticket.
 * Eliminar sigue siendo síncrono: si S3 falla se lanza ResponseStatusException (502) y la transacción hace rollback.
 */
@Service
public class EventoService {

    private static final Logger log = LoggerFactory.getLogger(EventoService.class);

    private final EventoRepository eventos;
    private final TicketPdfService tickets;
    private final RabbitTemplate rabbit;

    public EventoService(EventoRepository eventos, TicketPdfService tickets, RabbitTemplate rabbit) {
        this.eventos = eventos;
        this.tickets = tickets;
        this.rabbit = rabbit;
    }

    public List<Evento> listar() {
        return eventos.findAll();
    }

    public Evento buscar(Long id) {
        return eventos.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evento no encontrado"));
    }

    /** Publica la solicitud de creación; el id del evento lo asigna el consumidor al guardarlo. */
    public SolicitudTicket crear(Evento evento) {
        return publicar(SolicitudTicket.CREAR, null, evento);
    }

    /** Valida que el evento exista (404) y publica la solicitud de actualización. */
    public SolicitudTicket actualizar(Long id, Evento datos) {
        buscar(id);
        return publicar(SolicitudTicket.ACTUALIZAR, id, datos);
    }

    @Transactional
    public void eliminar(Long id) {
        buscar(id);
        tickets.borrar(id);
        eventos.deleteById(id);
        log.info("[TICKETS] Evento id={} eliminado", id);
    }

    public byte[] descargarTicket(Long id) {
        buscar(id);
        return tickets.descargar(id);
    }

    private SolicitudTicket publicar(String operacion, Long id, Evento datos) {
        SolicitudTicket solicitud = new SolicitudTicket(operacion, id, datos.getNombre(), datos.getFecha(),
                datos.getPrecio(), LocalDateTime.now());
        try {
            rabbit.convertAndSend(RabbitMQConfig.EXCHANGE_TICKETS, RabbitMQConfig.ROUTING_KEY_TICKETS, solicitud);
        } catch (AmqpException e) {
            log.warn("[TICKETS] No se pudo publicar la solicitud {}: {}", operacion, e.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No se pudo publicar la solicitud de ticket en la cola", e);
        }
        log.info("[TICKETS] Solicitud {} publicada en {}: eventoId={}, nombre={}", operacion,
                RabbitMQConfig.COLA_TICKETS, id, datos.getNombre());
        return solicitud;
    }
}
