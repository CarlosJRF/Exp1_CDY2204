package cl.duoc.eventos.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Body de POST /api/compras. */
public record CompraRequest(@NotNull Long eventoId, @Min(1) int cantidad) {
}
