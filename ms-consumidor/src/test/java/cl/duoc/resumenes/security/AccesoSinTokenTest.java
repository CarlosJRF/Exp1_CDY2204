package cl.duoc.resumenes.security;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.RequestBuilder;

/** US4: sin token válido ninguna ruta del consumidor responde ni toca la cola. */
class AccesoSinTokenTest extends JwtTestSupport {

    private void esperar401(RequestBuilder peticion) throws Exception {
        mvc.perform(peticion)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")));
    }

    @AfterEach
    void sinLlamadasAlServicio() {
        verifyNoInteractions(resumenes);
    }

    @Test
    void consumirSinToken() throws Exception {
        esperar401(post("/api/resumenes/consumir"));
    }

    @Test
    void listarSinToken() throws Exception {
        esperar401(get("/api/resumenes"));
    }

    @Test
    void obtenerSinToken() throws Exception {
        esperar401(get("/api/resumenes/1"));
    }

    @Test
    void tokenMalFormado() throws Exception {
        esperar401(post("/api/resumenes/consumir").header(HttpHeaders.AUTHORIZATION, "Bearer abc.def.ghi"));
    }

    @Test
    void tokenDeOtraAudiencia() throws Exception {
        String token = token(claimsValidos().audience("00000000-0000-0000-0000-000000000000").build(), CLAVE);
        mvc.perform(post("/api/resumenes/consumir").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")));
    }

    @Test
    void tokenFirmadoConOtraClave() throws Exception {
        String token = token(claimsValidos().build(), CLAVE_AJENA);
        esperar401(get("/api/resumenes").header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    @Test
    void metadataDelRecursoNoEsPublica() throws Exception {
        esperar401(get("/.well-known/oauth-protected-resource"));
    }
}
