package cl.duoc.eventos.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cl.duoc.eventos.config.SecurityConfig;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Feature 004: cada rol de Azure solo usa sus rutas; con un token válido sin el rol la respuesta es 403. */
class RolesTest extends JwtTestSupport {

    private static final String BODY = "{\"nombre\":\"Concierto Rock\",\"fecha\":\"2026-12-15\",\"precio\":25000}";

    private static MockHttpServletRequestBuilder con(MockHttpServletRequestBuilder peticion, String token) {
        return peticion.header(HttpHeaders.AUTHORIZATION, bearer(token));
    }

    private static MockHttpServletRequestBuilder conBody(MockHttpServletRequestBuilder peticion, String token, String body) {
        return con(peticion, token).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void descargadorPuedeDescargarElTicket() throws Exception {
        when(eventos.descargarTicket(1L)).thenReturn("%PDF-1.6".getBytes());
        mvc.perform(con(get("/api/eventos/1/ticket"), tokenConRoles(SecurityConfig.ROL_DESCARGA)))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/eventos", "/api/eventos/1"})
    void descargadorNoPuedeConsultarEventos(String ruta) throws Exception {
        mvc.perform(con(get(ruta), tokenConRoles(SecurityConfig.ROL_DESCARGA)))
                .andExpect(status().isForbidden())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, Matchers.containsString("insufficient_scope")));
        verifyNoInteractions(eventos);
    }

    @Test
    void descargadorNoPuedeCrearActualizarNiEliminar() throws Exception {
        String token = tokenConRoles(SecurityConfig.ROL_DESCARGA);
        mvc.perform(conBody(post("/api/eventos"), token, BODY)).andExpect(status().isForbidden());
        mvc.perform(conBody(put("/api/eventos/1"), token, BODY)).andExpect(status().isForbidden());
        mvc.perform(con(delete("/api/eventos/1"), token)).andExpect(status().isForbidden());
        verifyNoInteractions(eventos);
    }

    @Test
    void descargadorNoPuedeComprar() throws Exception {
        mvc.perform(conBody(post("/api/compras"), tokenConRoles(SecurityConfig.ROL_DESCARGA), "{\"eventoId\":1,\"cantidad\":2}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(compras);
    }

    @Test
    void gestorNoPuedeDescargarElTicket() throws Exception {
        mvc.perform(con(get("/api/eventos/1/ticket"), tokenConRoles(SecurityConfig.ROL_GESTOR)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(eventos);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/eventos", "/api/eventos/1/ticket"})
    void tokenSinRolesResponde403(String ruta) throws Exception {
        mvc.perform(con(get(ruta), tokenConRoles())).andExpect(status().isForbidden());
        verifyNoInteractions(eventos);
    }

    @Test
    void rolDesconocidoResponde403() throws Exception {
        mvc.perform(con(get("/api/eventos"), tokenConRoles("Otro.Rol"))).andExpect(status().isForbidden());
    }
}
