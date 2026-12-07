package cl.duoc.resumenes.security;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import cl.duoc.resumenes.service.ResumenCompraService.Consumo;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

/** US2/US3: con token válido el consumidor responde según el contrato. */
class TokenValidoTest extends JwtTestSupport {

    private static MockHttpServletRequestBuilder conToken(MockHttpServletRequestBuilder peticion) {
        return peticion.header(HttpHeaders.AUTHORIZATION, bearer(tokenValido()));
    }

    @Test
    void consumirBoletaNuevaResponde201() throws Exception {
        when(resumenes.consumir()).thenReturn(Optional.of(new Consumo(null, true)));
        mvc.perform(conToken(post("/api/resumenes/consumir"))).andExpect(status().isCreated());
    }

    @Test
    void consumirBoletaYaRegistradaResponde200() throws Exception {
        when(resumenes.consumir()).thenReturn(Optional.of(new Consumo(null, false)));
        mvc.perform(conToken(post("/api/resumenes/consumir"))).andExpect(status().isOk());
    }

    @Test
    void colaVaciaResponde204() throws Exception {
        when(resumenes.consumir()).thenReturn(Optional.empty());
        mvc.perform(conToken(post("/api/resumenes/consumir"))).andExpect(status().isNoContent());
    }

    @Test
    void falloDeColaOBdResponde502() throws Exception {
        when(resumenes.consumir()).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Error"));
        mvc.perform(conToken(post("/api/resumenes/consumir"))).andExpect(status().isBadGateway());
    }

    @Test
    void listar() throws Exception {
        when(resumenes.listar()).thenReturn(List.of());
        mvc.perform(conToken(get("/api/resumenes"))).andExpect(status().isOk());
    }

    @Test
    void inexistenteResponde404() throws Exception {
        when(resumenes.buscar(anyLong())).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Resumen no encontrado"));
        mvc.perform(conToken(get("/api/resumenes/99"))).andExpect(status().isNotFound());
    }
}
