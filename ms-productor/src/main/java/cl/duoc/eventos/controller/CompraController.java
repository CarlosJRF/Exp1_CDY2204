package cl.duoc.eventos.controller;

import cl.duoc.eventos.dto.CompraRequest;
import cl.duoc.eventos.dto.ResumenCompra;
import cl.duoc.eventos.service.CompraService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/compras")
public class CompraController {

    private final CompraService compras;

    public CompraController(CompraService compras) {
        this.compras = compras;
    }

    /** Crea el resumen de compra y lo deja en la cola; 202 porque el registro lo hace el consumidor. */
    @PostMapping
    public ResponseEntity<ResumenCompra> comprar(@Valid @RequestBody CompraRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(compras.comprar(request));
    }
}
