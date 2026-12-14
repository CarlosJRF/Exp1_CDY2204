package cl.duoc.resumenes.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cl.duoc.resumenes.dto.SolicitudTicket;
import cl.duoc.resumenes.model.Evento;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/** Formato del ticket: datos de la empresa, del evento y el detalle con neto, IVA y total (sin Spring ni S3). */
class TicketPdfTest {

    private static Evento evento(String nombre, String precio) {
        Evento e = new Evento();
        e.setId(7L);
        e.setNombre(nombre);
        e.setFecha(LocalDate.of(2026, 12, 15));
        e.setPrecio(new BigDecimal(precio));
        return e;
    }

    private static String texto(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    @Test
    void ticketIncluyeEmpresaEventoYDetalleDelCobro() throws IOException {
        byte[] pdf = TicketPdf.generar(evento("Concierto Rock", "25000"), SolicitudTicket.CREAR);
        Files.write(Path.of("target", "ticket-ejemplo.pdf"), pdf); // para revisarlo a mano
        String t = texto(pdf);
        assertThat(new String(pdf, 0, 4)).isEqualTo("%PDF");
        assertThat(t).contains("DUOC EVENTOS", "DE-000007", "Concierto Rock", "Martes 15 de diciembre de 2026",
                "#7", "Emitido", "15/12/2026");
        // 25.000 con IVA incluido: neto 21.008 + IVA 3.992
        assertThat(t).contains("$25.000", "$21.008", "$3.992", "TOTAL");
    }

    @Test
    void ticketActualizadoIndicaReemision() throws IOException {
        byte[] pdf = TicketPdf.generar(evento("Concierto Rock - Nueva fecha", "30000"), SolicitudTicket.ACTUALIZAR);
        Files.write(Path.of("target", "ticket-reemitido.pdf"), pdf);
        assertThat(texto(pdf)).contains("Reemitido (evento modificado)", "$30.000");
    }

    @Test
    void nombreConEmojiFallaComoAntes() {
        // Este error es uno de los simulados de la demo (va a la DLQ): debe seguir ocurriendo
        assertThatThrownBy(() -> TicketPdf.generar(evento("Fiesta 🎉", "1000"), SolicitudTicket.CREAR))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
