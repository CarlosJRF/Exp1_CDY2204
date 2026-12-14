package cl.duoc.eventos.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/**
 * Ticket PDF de cada evento en S3 (clave evento{id}/ticket.pdf). El PDF lo genera y sube el consumidor;
 * aquí solo se descarga y se borra. Es la única clase del productor que toca S3.
 */
@Service
public class TicketPdfService {

    private static final Logger log = LoggerFactory.getLogger(TicketPdfService.class);

    private final S3Client s3;
    private final String bucket;

    public TicketPdfService(S3Client s3, @Value("${app.s3.bucket}") String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    public static String clave(Long eventoId) {
        return "evento" + eventoId + "/ticket.pdf";
    }

    /** Lee el PDF desde S3 (404 si el consumidor aún no lo genera). */
    public byte[] descargar(Long eventoId) {
        validarBucket();
        try {
            return s3.getObjectAsBytes(b -> b.bucket(bucket).key(clave(eventoId))).asByteArray();
        } catch (NoSuchKeyException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "PDF no encontrado en S3");
        } catch (SdkException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Error al descargar de S3: " + e.getMessage());
        }
    }

    public void borrar(Long eventoId) {
        validarBucket();
        try {
            s3.deleteObject(b -> b.bucket(bucket).key(clave(eventoId)));
        } catch (SdkException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Error al borrar de S3: " + e.getMessage());
        }
        log.info("[TICKETS] PDF borrado de S3 clave={}", clave(eventoId));
    }

    private void validarBucket() {
        if (bucket.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "S3_BUCKET no está configurado");
        }
    }
}
