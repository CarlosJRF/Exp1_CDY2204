package cl.duoc.resumenes.security;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import cl.duoc.resumenes.config.SecurityConfig;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Feature 004: el consumidor solo atiende al rol gestor; el descargador y un token sin roles reciben 403. */
class RolesTest extends JwtTestSupport {

    private static MockHttpServletRequestBuilder con(MockHttpServletRequestBuilder peticion, String token) {
        return peticion.header(HttpHeaders.AUTHORIZATION, bearer(token));
    }

    @Test
    void gestorPuedeListar() throws Exception {
        when(resumenes.listar()).thenReturn(List.of());
        mvc.perform(con(get("/api/resumenes"), tokenConRoles(SecurityConfig.ROL_GESTOR))).andExpect(status().isOk());
    }

    @Test
    void descargadorNoPuedeConsumirNiListar() throws Exception {
        String token = tokenConRoles(SecurityConfig.ROL_DESCARGA);
        mvc.perform(con(post("/api/resumenes/consumir"), token)).andExpect(status().isForbidden());
        mvc.perform(con(get("/api/resumenes"), token)).andExpect(status().isForbidden());
        mvc.perform(con(get("/api/resumenes/1"), token)).andExpect(status().isForbidden());
        verifyNoInteractions(resumenes);
    }

    @Test
    void tokenSinRolesResponde403() throws Exception {
        mvc.perform(con(post("/api/resumenes/consumir"), tokenConRoles())).andExpect(status().isForbidden());
        verifyNoInteractions(resumenes);
    }
}
