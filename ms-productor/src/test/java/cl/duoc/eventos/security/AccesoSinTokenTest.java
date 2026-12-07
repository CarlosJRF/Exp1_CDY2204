package cl.duoc.eventos.security;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.RequestBuilder;

/** US1: sin token (o con un token que no es JWT) ninguna ruta responde ni toca el servicio. */
class AccesoSinTokenTest extends JwtTestSupport {

    private static final String BODY = "{\"nombre\":\"Concierto Rock\",\"fecha\":\"2026-12-15\",\"precio\":25000}";

    private void esperar401(RequestBuilder peticion) throws Exception {
        mvc.perform(peticion)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")));
    }

    @AfterEach
    void sinLlamadasAlServicio() {
        verifyNoInteractions(eventos, compras);
    }

    @Test
    void listarSinToken() throws Exception {
        esperar401(get("/api/eventos"));
    }

    @Test
    void obtenerSinToken() throws Exception {
        esperar401(get("/api/eventos/1"));
    }

    @Test
    void crearSinToken() throws Exception {
        esperar401(post("/api/eventos").contentType(MediaType.APPLICATION_JSON).content(BODY));
    }

    @Test
    void actualizarSinToken() throws Exception {
        esperar401(put("/api/eventos/1").contentType(MediaType.APPLICATION_JSON).content(BODY));
    }

    @Test
    void eliminarSinToken() throws Exception {
        esperar401(delete("/api/eventos/1"));
    }

    @Test
    void ticketSinToken() throws Exception {
        esperar401(get("/api/eventos/1/ticket"));
    }

    @Test
    void comprarSinToken() throws Exception {
        esperar401(post("/api/compras").contentType(MediaType.APPLICATION_JSON).content("{\"eventoId\":1,\"cantidad\":2}"));
    }

    @Test
    void esquemaBasic() throws Exception {
        esperar401(get("/api/eventos").header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"));
    }

    @Test
    void tokenMalFormado() throws Exception {
        esperar401(get("/api/eventos").header(HttpHeaders.AUTHORIZATION, "Bearer abc.def.ghi"));
    }

    @Test
    void rutaInexistenteSinToken() throws Exception {
        esperar401(get("/no-existe"));
    }

    @Test
    void metadataDelRecursoNoEsPublica() throws Exception {
        // Spring Security 7 publica este endpoint (RFC 9728) por defecto; SecurityConfig lo quita
        esperar401(get("/.well-known/oauth-protected-resource"));
    }
}
