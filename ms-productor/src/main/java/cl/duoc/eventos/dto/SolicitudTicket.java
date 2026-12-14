package cl.duoc.eventos.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Solicitud de generación de ticket que se publica en la cola tickets-evento.
 * operacion: CREAR (eventoId null) o ACTUALIZAR (eventoId del evento existente).
 */
public record SolicitudTicket(String operacion, Long eventoId, String nombre, LocalDate fecha,
                              BigDecimal precio, LocalDateTime solicitadoEn) {

    public static final String CREAR = "CREAR";
    public static final String ACTUALIZAR = "ACTUALIZAR";
}
