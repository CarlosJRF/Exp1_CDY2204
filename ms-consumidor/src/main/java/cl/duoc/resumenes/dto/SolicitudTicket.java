package cl.duoc.resumenes.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Solicitud de ticket tal como la publica el productor en la cola tickets-evento (JSON). */
public record SolicitudTicket(String operacion, Long eventoId, String nombre, LocalDate fecha,
                              BigDecimal precio, LocalDateTime solicitadoEn) {

    public static final String CREAR = "CREAR";
    public static final String ACTUALIZAR = "ACTUALIZAR";

    /**
     * Se revalida porque el mensaje puede llegar sin pasar por el productor (por ejemplo, publicado a mano).
     * Devuelve el motivo por el que la solicitud es inválida, o null si es válida.
     */
    public String error() {
        if (!CREAR.equals(operacion) && !ACTUALIZAR.equals(operacion)) {
            return "operación desconocida: " + operacion;
        }
        if (ACTUALIZAR.equals(operacion) && eventoId == null) {
            return "ACTUALIZAR sin eventoId";
        }
        if (nombre == null || nombre.isBlank()) {
            return "falta el nombre";
        }
        if (fecha == null) {
            return "falta la fecha";
        }
        if (precio == null) {
            return "falta el precio";
        }
        if (precio.signum() < 0) {
            return "precio negativo: " + precio;
        }
        return null;
    }
}
