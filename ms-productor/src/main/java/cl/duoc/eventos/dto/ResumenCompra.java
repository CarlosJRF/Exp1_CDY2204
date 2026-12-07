package cl.duoc.eventos.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Boleta (resumen de compra): se publica en la cola y se devuelve al cliente. No se guarda en el productor. */
public record ResumenCompra(String codigoBoleta, Long eventoId, String evento, LocalDate fechaEvento,
                            int cantidad, BigDecimal precioUnitario, BigDecimal precioTotal,
                            LocalDateTime fechaCompra) {
}
