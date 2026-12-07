package cl.duoc.resumenes.model;

import cl.duoc.resumenes.dto.BoletaMensaje;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Resumen de compra registrado a partir de una boleta consumida de la cola. */
@Entity
@Table(name = "resumenes_compra")
public class ResumenCompra {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Único: una boleta reentregada no se registra dos veces
    @Column(nullable = false, unique = true)
    private String codigoBoleta;

    // Sin FK: el evento vive en la BD del productor
    @Column(nullable = false)
    private Long eventoId;

    @Column(nullable = false)
    private String evento;

    @Column(nullable = false)
    private LocalDate fechaEvento;

    @Column(nullable = false)
    private int cantidad;

    @Column(nullable = false)
    private BigDecimal precioUnitario;

    @Column(nullable = false)
    private BigDecimal precioTotal;

    @Column(nullable = false)
    private LocalDateTime fechaCompra;

    @Column(nullable = false)
    private LocalDateTime fechaRegistro;

    protected ResumenCompra() {
    }

    public static ResumenCompra desde(BoletaMensaje b) {
        ResumenCompra r = new ResumenCompra();
        r.codigoBoleta = b.codigoBoleta();
        r.eventoId = b.eventoId();
        r.evento = b.evento();
        r.fechaEvento = b.fechaEvento();
        r.cantidad = b.cantidad();
        r.precioUnitario = b.precioUnitario();
        r.precioTotal = b.precioTotal();
        r.fechaCompra = b.fechaCompra();
        r.fechaRegistro = LocalDateTime.now();
        return r;
    }

    public Long getId() { return id; }
    public String getCodigoBoleta() { return codigoBoleta; }
    public Long getEventoId() { return eventoId; }
    public String getEvento() { return evento; }
    public LocalDate getFechaEvento() { return fechaEvento; }
    public int getCantidad() { return cantidad; }
    public BigDecimal getPrecioUnitario() { return precioUnitario; }
    public BigDecimal getPrecioTotal() { return precioTotal; }
    public LocalDateTime getFechaCompra() { return fechaCompra; }
    public LocalDateTime getFechaRegistro() { return fechaRegistro; }
}
