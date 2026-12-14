package cl.duoc.resumenes.service;

import cl.duoc.resumenes.dto.SolicitudTicket;
import cl.duoc.resumenes.model.Evento;
import cl.duoc.resumenes.repository.EventoRepository;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Procesa una solicitud de ticket: guarda (o actualiza) el evento, genera el PDF en memoria con PDFBox y lo sube
 * a S3 con la clave evento{id}/ticket.pdf. Todo en una transacción: si el PDF o S3 fallan, el evento no queda
 * guardado y la excepción llega al listener, que rechaza el mensaje hacia la DLQ.
 */
@Service
public class TicketService {

    private static final Logger log = LoggerFactory.getLogger(TicketService.class);

    private final EventoRepository eventos;
    private final S3Client s3;
    private final String bucket;

    public TicketService(EventoRepository eventos, S3Client s3, @Value("${app.s3.bucket}") String bucket) {
        this.eventos = eventos;
        this.s3 = s3;
        this.bucket = bucket;
    }

    public static String clave(Long eventoId) {
        return "evento" + eventoId + "/ticket.pdf";
    }

    @Transactional
    public Evento procesar(SolicitudTicket solicitud) {
        Evento evento = SolicitudTicket.CREAR.equals(solicitud.operacion())
                ? new Evento()
                : eventos.findById(solicitud.eventoId())
                        .orElseThrow(() -> new IllegalStateException("el evento id=" + solicitud.eventoId() + " no existe"));
        evento.setNombre(solicitud.nombre());
        evento.setFecha(solicitud.fecha());
        evento.setPrecio(solicitud.precio());
        Evento guardado = eventos.saveAndFlush(evento); // primero se guarda para tener el id de la clave S3
        log.info("[TICKETS] Evento {} en BD id={} (se confirma al terminar)",
                SolicitudTicket.CREAR.equals(solicitud.operacion()) ? "guardado" : "actualizado", guardado.getId());

        byte[] pdf = generarPdf(guardado);
        log.info("[TICKETS] PDF generado ({} bytes)", pdf.length);

        if (bucket.isBlank()) {
            throw new IllegalStateException("S3_BUCKET no está configurado");
        }
        s3.putObject(b -> b.bucket(bucket).key(clave(guardado.getId())).contentType("application/pdf"),
                RequestBody.fromBytes(pdf));
        log.info("[TICKETS] PDF subido a S3 bucket={} clave={}", bucket, clave(guardado.getId()));
        return guardado;
    }

    private byte[] generarPdf(Evento evento) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            PDPage pagina = new PDPage();
            doc.addPage(pagina);
            try (PDPageContentStream cs = new PDPageContentStream(doc, pagina)) {
                cs.beginText();
                cs.newLineAtOffset(60, 720);
                cs.setLeading(22);
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), 22);
                cs.showText("Ticket del evento");
                cs.newLine();
                cs.newLine();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 13);
                for (String linea : List.of(
                        "Evento N°: " + evento.getId(),
                        "Nombre: " + evento.getNombre(),
                        "Fecha: " + evento.getFecha(),
                        "Precio: $" + evento.getPrecio(),
                        "Generado: " + LocalDateTime.now().withNano(0))) {
                    cs.showText(linea);
                    cs.newLine();
                }
                cs.endText();
            }
            doc.save(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
