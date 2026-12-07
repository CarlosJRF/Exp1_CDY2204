package cl.duoc.resumenes.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Boleta tal como la publica el productor en la cola (JSON). */
public record BoletaMensaje(String codigoBoleta, Long eventoId, String evento, LocalDate fechaEvento,
                            Integer cantidad, BigDecimal precioUnitario, BigDecimal precioTotal,
                            LocalDateTime fechaCompra) {

    /** true si trae todos los datos obligatorios del resumen. */
    public boolean completa() {
        return codigoBoleta != null && !codigoBoleta.isBlank() && eventoId != null && evento != null
                && fechaEvento != null && cantidad != null && precioUnitario != null && precioTotal != null
                && fechaCompra != null;
    }
}
