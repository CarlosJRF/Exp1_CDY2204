package cl.duoc.resumenes.service;

import cl.duoc.resumenes.config.RabbitMQConfig;
import cl.duoc.resumenes.dto.BoletaMensaje;
import cl.duoc.resumenes.model.ResumenCompra;
import cl.duoc.resumenes.repository.ResumenCompraRepository;
import com.rabbitmq.client.GetResponse;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

/**
 * Consume boletas de la cola bajo demanda y las registra en la BD. Única clase del consumidor que toca RabbitMQ.
 * La boleta se confirma (ack) solo después de guardarla: si el guardado falla vuelve a la cola.
 */
@Service
public class ResumenCompraService {

    /** Resultado de un consumo: el resumen y si se creó ahora (false = la boleta ya estaba registrada). */
    public record Consumo(ResumenCompra resumen, boolean nuevo) {
    }

    private final ResumenCompraRepository resumenes;
    private final RabbitTemplate rabbit;
    private final JsonMapper json;

    public ResumenCompraService(ResumenCompraRepository resumenes, RabbitTemplate rabbit, JsonMapper json) {
        this.resumenes = resumenes;
        this.rabbit = rabbit;
        this.json = json;
    }

    /** Extrae UNA boleta de la cola y la registra. Vacío si la cola no tiene mensajes. */
    public Optional<Consumo> consumir() {
        try {
            return Optional.ofNullable(rabbit.execute(canal -> {
                GetResponse mensaje = canal.basicGet(RabbitMQConfig.COLA, false); // sin ack automático
                if (mensaje == null) {
                    return null;
                }
                long tag = mensaje.getEnvelope().getDeliveryTag();

                BoletaMensaje boleta = leer(mensaje.getBody());
                if (boleta == null) {
                    canal.basicNack(tag, false, false); // inválida: se descarta para no bloquear la cola
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Mensaje de la cola inválido; se descartó");
                }

                Consumo consumo;
                try {
                    consumo = resumenes.findByCodigoBoleta(boleta.codigoBoleta())
                            .map(r -> new Consumo(r, false))
                            .orElseGet(() -> new Consumo(resumenes.saveAndFlush(ResumenCompra.desde(boleta)), true));
                } catch (RuntimeException e) {
                    canal.basicNack(tag, false, true); // error de BD: la boleta vuelve a la cola
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No se pudo registrar la boleta; sigue en la cola", e);
                }
                canal.basicAck(tag, false);
                return consumo;
            }));
        } catch (AmqpException e) {
            // RabbitTemplate envuelve las excepciones lanzadas dentro del callback
            if (e.getCause() instanceof ResponseStatusException error) {
                throw error;
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No se pudo leer la cola", e);
        }
    }

    public List<ResumenCompra> listar() {
        return resumenes.findAll(Sort.by("id"));
    }

    public ResumenCompra buscar(Long id) {
        return resumenes.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Resumen no encontrado"));
    }

    /** Convierte el JSON de la cola; null si no es una boleta completa. */
    private BoletaMensaje leer(byte[] cuerpo) {
        try {
            BoletaMensaje boleta = json.readValue(cuerpo, BoletaMensaje.class);
            return boleta != null && boleta.completa() ? boleta : null;
        } catch (JacksonException e) {
            return null;
        }
    }
}
