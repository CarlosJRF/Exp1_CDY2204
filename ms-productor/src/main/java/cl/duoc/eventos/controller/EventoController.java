package cl.duoc.eventos.controller;

import cl.duoc.eventos.dto.SolicitudTicket;
import cl.duoc.eventos.model.Evento;
import cl.duoc.eventos.service.EventoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/eventos")
public class EventoController {

    private final EventoService eventos;

    public EventoController(EventoService eventos) {
        this.eventos = eventos;
    }

    @GetMapping
    public List<Evento> listar() {
        return eventos.listar();
    }

    @GetMapping("/{id}")
    public Evento obtener(@PathVariable Long id) {
        return eventos.buscar(id);
    }

    /** Publica la solicitud de creación en la cola: el consumidor guarda el evento y genera su ticket. */
    @PostMapping
    public ResponseEntity<SolicitudTicket> crear(@Valid @RequestBody Evento evento) {
        return ResponseEntity.accepted().body(eventos.crear(evento));
    }

    /** Publica la solicitud de actualización en la cola: el consumidor actualiza el evento y regenera el ticket. */
    @PutMapping("/{id}")
    public ResponseEntity<SolicitudTicket> actualizar(@PathVariable Long id, @Valid @RequestBody Evento datos) {
        return ResponseEntity.accepted().body(eventos.actualizar(id, datos));
    }

    /** Elimina el ticket PDF de S3 y el evento. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> eliminar(@PathVariable Long id) {
        eventos.eliminar(id);
        return ResponseEntity.noContent().build();
    }

    /** Descarga el ticket PDF del evento leído desde S3. */
    @GetMapping("/{id}/ticket")
    public ResponseEntity<byte[]> descargarTicket(@PathVariable Long id) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"evento" + id + "-ticket.pdf\"")
                .body(eventos.descargarTicket(id));
    }
}
