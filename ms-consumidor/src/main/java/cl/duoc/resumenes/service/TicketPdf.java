package cl.duoc.resumenes.service;

import cl.duoc.resumenes.dto.SolicitudTicket;
import cl.duoc.resumenes.model.Evento;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/**
 * Dibuja el ticket PDF de un evento (empresa ficticia "Duoc Eventos") con PDFBox, en memoria.
 * Solo usa fuentes Standard14: un carácter fuera de WinAnsi (p. ej. un emoji) lanza IllegalArgumentException,
 * que el listener convierte en rechazo hacia la DLQ.
 */
final class TicketPdf {

    private static final float ANCHO = 612;
    private static final float ALTO = 470;
    private static final float MARGEN = 20;
    /** Línea perforada que separa el cuerpo del talón. */
    private static final float CORTE = 440;

    private static final Color AZUL = new Color(13, 38, 89);
    private static final Color DORADO = new Color(242, 179, 33);
    private static final Color GRIS = new Color(110, 110, 110);
    private static final Color GRIS_CLARO = new Color(235, 238, 243);

    private static final BigDecimal IVA = new BigDecimal("0.19");
    private static final Locale ES = Locale.of("es", "CL");
    private static final DateTimeFormatter FECHA_LARGA = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' yyyy", ES);
    private static final DateTimeFormatter FECHA_CORTA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    private final PDType1Font normal = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private final PDType1Font negrita = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    private TicketPdf() {
    }

    /** Número de ticket visible: DE-000001 a partir del id del evento. */
    static String codigo(Long eventoId) {
        return "DE-%06d".formatted(eventoId);
    }

    static byte[] generar(Evento evento, String operacion) {
        return new TicketPdf().dibujar(evento, operacion, LocalDateTime.now().withNano(0));
    }

    private byte[] dibujar(Evento e, String operacion, LocalDateTime emitido) {
        String codigo = codigo(e.getId());
        BigDecimal total = e.getPrecio().setScale(0, RoundingMode.HALF_UP);
        BigDecimal neto = total.divide(BigDecimal.ONE.add(IVA), 0, RoundingMode.HALF_UP);
        BigDecimal iva = total.subtract(neto);

        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            PDPage pagina = new PDPage(new PDRectangle(ANCHO, ALTO));
            doc.addPage(pagina);
            doc.getDocumentInformation().setTitle("Ticket " + codigo + " - Duoc Eventos");
            doc.getDocumentInformation().setAuthor("Duoc Eventos");
            try (PDPageContentStream cs = new PDPageContentStream(doc, pagina)) {
                // Marco exterior y franja superior
                cs.setStrokingColor(AZUL);
                cs.setLineWidth(1.5f);
                cs.addRect(MARGEN, MARGEN, ANCHO - 2 * MARGEN, ALTO - 2 * MARGEN);
                cs.stroke();
                rectangulo(cs, MARGEN, ALTO - MARGEN - 60, ANCHO - 2 * MARGEN, 60, AZUL);
                rectangulo(cs, MARGEN, ALTO - MARGEN - 64, ANCHO - 2 * MARGEN, 4, DORADO);
                texto(cs, negrita, 22, Color.WHITE, 36, 420, "DUOC EVENTOS");
                texto(cs, normal, 10, Color.WHITE, 36, 404, "Ticket electrónico de acceso");
                texto(cs, normal, 8, DORADO, CORTE + 12, 424, "N° DE TICKET");
                texto(cs, negrita, 15, Color.WHITE, CORTE + 12, 406, codigo);

                // Línea perforada entre cuerpo y talón
                cs.setStrokingColor(GRIS);
                cs.setLineWidth(0.8f);
                cs.setLineDashPattern(new float[] {4, 3}, 0);
                linea(cs, CORTE, MARGEN + 6, CORTE, ALTO - MARGEN - 70);
                cs.setLineDashPattern(new float[] {}, 0);

                // Datos del evento
                etiqueta(cs, 36, 368, "EVENTO");
                texto(cs, negrita, ajustar(e.getNombre(), 18, CORTE - 50), AZUL, 36, 348, e.getNombre());
                etiqueta(cs, 36, 322, "FECHA DEL EVENTO");
                texto(cs, normal, 11, Color.BLACK, 36, 308, capitalizar(e.getFecha().format(FECHA_LARGA)));
                etiqueta(cs, 280, 322, "ID EVENTO");
                texto(cs, normal, 11, Color.BLACK, 280, 308, "#" + e.getId());
                etiqueta(cs, 36, 290, "RECINTO");
                texto(cs, normal, 11, Color.BLACK, 36, 276, "Centro de Eventos Duoc, Santiago");
                etiqueta(cs, 280, 290, "ACCESO");
                texto(cs, normal, 11, Color.BLACK, 280, 276, "General - 1 persona");

                // Detalle del cobro
                rectangulo(cs, 30, 242, CORTE - 40, 18, GRIS_CLARO);
                texto(cs, negrita, 9, AZUL, 36, 248, "DETALLE");
                texto(cs, negrita, 9, AZUL, 236, 248, "CANT.");
                derecha(cs, negrita, 9, AZUL, 340, 248, "P. UNITARIO");
                derecha(cs, negrita, 9, AZUL, 424, 248, "TOTAL");
                texto(cs, normal, 10, Color.BLACK, 36, 228, "Entrada general");
                texto(cs, normal, 10, Color.BLACK, 244, 228, "1");
                derecha(cs, normal, 10, Color.BLACK, 340, 228, pesos(total));
                derecha(cs, normal, 10, Color.BLACK, 424, 228, pesos(total));
                cs.setStrokingColor(GRIS);
                cs.setLineWidth(0.5f);
                linea(cs, 30, 220, CORTE - 10, 220);
                fila(cs, 206, "Monto neto", pesos(neto));
                fila(cs, 192, "IVA (19%)", pesos(iva));
                cs.setStrokingColor(AZUL);
                cs.setLineWidth(1.2f);
                linea(cs, 250, 184, CORTE - 10, 184);
                texto(cs, negrita, 13, AZUL, 256, 168, "TOTAL");
                derecha(cs, negrita, 13, AZUL, 424, 168, pesos(total));

                // Emisión
                String estado = SolicitudTicket.ACTUALIZAR.equals(operacion) ? "Reemitido (evento modificado)" : "Emitido";
                etiqueta(cs, 36, 206, "EMISIÓN");
                texto(cs, normal, 9, Color.BLACK, 36, 194, estado);
                texto(cs, normal, 9, Color.BLACK, 36, 182, emitido.format(FECHA_HORA));
                etiqueta(cs, 36, 164, "MEDIO DE ENTREGA");
                texto(cs, normal, 9, Color.BLACK, 36, 152, "Ticket digital (S3)");

                // Condiciones
                cs.setStrokingColor(GRIS);
                cs.setLineWidth(0.5f);
                linea(cs, 30, 136, CORTE - 10, 136);
                float y = 122;
                for (String condicion : new String[] {
                        "Válido para una persona. Presenta este ticket (impreso o en tu celular) en el acceso.",
                        "Las puertas abren una hora antes del inicio. No se permite el reingreso.",
                        "Ante cambios del evento, el ticket se reemite con el mismo número.",
                        "Duoc Eventos es una empresa ficticia: documento de demostración académica (CDY2204)."}) {
                    texto(cs, normal, 7.5f, GRIS, 36, y, "- " + condicion);
                    y -= 11;
                }

                // Talón: admisión, código de barras y resumen
                texto(cs, normal, 8, GRIS, CORTE + 12, 368, "ADMITE");
                texto(cs, negrita, 40, AZUL, CORTE + 12, 328, "1");
                texto(cs, normal, 8, GRIS, CORTE + 40, 330, "PERSONA");
                codigoDeBarras(cs, codigo, CORTE + 12, 220, 120, 80);
                texto(cs, normal, 8, Color.BLACK, CORTE + 12, 208, codigo);
                etiqueta(cs, CORTE + 12, 182, "FECHA");
                texto(cs, negrita, 11, Color.BLACK, CORTE + 12, 168, e.getFecha().format(FECHA_CORTA));
                etiqueta(cs, CORTE + 12, 146, "TOTAL");
                texto(cs, negrita, 11, Color.BLACK, CORTE + 12, 132, pesos(total));
                texto(cs, normal, 7, GRIS, CORTE + 12, 40, "Duoc Eventos");
            }
            doc.save(salida);
            return salida.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    // ---------------------------------------------------------------- utilidades de dibujo

    private void texto(PDPageContentStream cs, PDType1Font fuente, float tam, Color color, float x, float y, String s)
            throws IOException {
        cs.beginText();
        cs.setFont(fuente, tam);
        cs.setNonStrokingColor(color);
        cs.newLineAtOffset(x, y);
        cs.showText(s);
        cs.endText();
    }

    private void derecha(PDPageContentStream cs, PDType1Font fuente, float tam, Color color, float x, float y, String s)
            throws IOException {
        texto(cs, fuente, tam, color, x - fuente.getStringWidth(s) / 1000 * tam, y, s);
    }

    private void etiqueta(PDPageContentStream cs, float x, float y, String s) throws IOException {
        texto(cs, negrita, 7.5f, GRIS, x, y, s);
    }

    private void fila(PDPageContentStream cs, float y, String concepto, String monto) throws IOException {
        texto(cs, normal, 10, Color.BLACK, 256, y, concepto);
        derecha(cs, normal, 10, Color.BLACK, 424, y, monto);
    }

    private static void rectangulo(PDPageContentStream cs, float x, float y, float w, float h, Color color)
            throws IOException {
        cs.setNonStrokingColor(color);
        cs.addRect(x, y, w, h);
        cs.fill();
    }

    private static void linea(PDPageContentStream cs, float x1, float y1, float x2, float y2) throws IOException {
        cs.moveTo(x1, y1);
        cs.lineTo(x2, y2);
        cs.stroke();
    }

    /** Tamaño de letra (18 → 11) para que el nombre quepa en el ancho dado; valida también los caracteres. */
    private float ajustar(String s, float tam, float ancho) throws IOException {
        while (tam > 11 && negrita.getStringWidth(s) / 1000 * tam > ancho) {
            tam -= 1;
        }
        return tam;
    }

    /** Barras decorativas derivadas del número de ticket (siempre iguales para el mismo ticket). */
    private static void codigoDeBarras(PDPageContentStream cs, String codigo, float x, float y, float ancho, float alto)
            throws IOException {
        byte[] hash;
        try {
            hash = MessageDigest.getInstance("SHA-256").digest(codigo.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        cs.setNonStrokingColor(Color.BLACK);
        float cx = x;
        for (int i = 0; cx < x + ancho - 3; i++) {
            int b = hash[i % hash.length] & 0xFF;
            float barra = 1 + (b % 3);
            float espacio = 1 + ((b >> 3) % 2);
            cs.addRect(cx, y, barra, alto);
            cx += barra + espacio;
        }
        cs.fill();
    }

    private static String pesos(BigDecimal monto) {
        DecimalFormatSymbols simbolos = new DecimalFormatSymbols(ES);
        simbolos.setGroupingSeparator('.');
        return "$" + new DecimalFormat("#,##0", simbolos).format(monto);
    }

    private static String capitalizar(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
