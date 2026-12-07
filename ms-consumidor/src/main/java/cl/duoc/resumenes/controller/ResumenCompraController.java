package cl.duoc.resumenes.controller;

import cl.duoc.resumenes.model.ResumenCompra;
import cl.duoc.resumenes.service.ResumenCompraService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/resumenes")
public class ResumenCompraController {

    private final ResumenCompraService resumenes;

    public ResumenCompraController(ResumenCompraService resumenes) {
        this.resumenes = resumenes;
    }

    /** Toma una boleta de la cola y la registra: 201 nueva, 200 ya registrada, 204 cola vacía. */
    @PostMapping("/consumir")
    public ResponseEntity<ResumenCompra> consumir() {
        return resumenes.consumir()
                .map(c -> ResponseEntity.status(c.nuevo() ? HttpStatus.CREATED : HttpStatus.OK).body(c.resumen()))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping
    public List<ResumenCompra> listar() {
        return resumenes.listar();
    }

    @GetMapping("/{id}")
    public ResumenCompra obtener(@PathVariable Long id) {
        return resumenes.buscar(id);
    }
}
