package cl.duoc.eventos.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import cl.duoc.eventos.dto.ResumenCompra;
import cl.duoc.eventos.dto.SolicitudTicket;
import cl.duoc.eventos.model.Evento;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import cl.duoc.eventos.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

/** US2: con un token válido los endpoints responden igual que antes de agregar la seguridad. */
class TokenValidoTest extends JwtTestSupport {

    private static final String BODY = "{\"nombre\":\"Concierto Rock\",\"fecha\":\"2026-12-15\",\"precio\":25000}";

    private static final String COMPRA = "{\"eventoId\":1,\"cantidad\":2}";

    private static MockHttpServletRequestBuilder conToken(MockHttpServletRequestBuilder peticion) {
        return peticion.header(HttpHeaders.AUTHORIZATION, bearer(tokenValido()));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String body) {
        return conToken(peticion).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void listar() throws Exception {
        when(eventos.listar()).thenReturn(List.of());
        mvc.perform(conToken(get("/api/eventos"))).andExpect(status().isOk());
    }

    @Test
    void obtener() throws Exception {
        when(eventos.buscar(1L)).thenReturn(new Evento());
        mvc.perform(conToken(get("/api/eventos/1"))).andExpect(status().isOk());
    }

    @Test
    void crear() throws Exception {
        when(eventos.crear(any())).thenReturn(new SolicitudTicket(SolicitudTicket.CREAR, null, "Concierto Rock",
                LocalDate.of(2026, 12, 15), new BigDecimal("25000"), LocalDateTime.now()));
        mvc.perform(json(post("/api/eventos"), BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.operacion").value("CREAR"));
    }

    @Test
    void actualizar() throws Exception {
        when(eventos.actualizar(eq(1L), any())).thenReturn(new SolicitudTicket(SolicitudTicket.ACTUALIZAR, 1L,
                "Concierto Rock", LocalDate.of(2026, 12, 15), new BigDecimal("25000"), LocalDateTime.now()));
        mvc.perform(json(put("/api/eventos/1"), BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.eventoId").value(1));
    }

    @Test
    void eliminar() throws Exception {
        mvc.perform(conToken(delete("/api/eventos/1"))).andExpect(status().isNoContent());
    }

    @Test
    void descargarTicket() throws Exception {
        when(eventos.descargarTicket(1L)).thenReturn("%PDF-1.6".getBytes());
        mvc.perform(get("/api/eventos/1/ticket").header(HttpHeaders.AUTHORIZATION,
                        bearer(tokenConRoles(SecurityConfig.ROL_DESCARGA))))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }

    @Test
    void comprarResponde202ConLaBoleta() throws Exception {
        when(compras.comprar(any())).thenReturn(new ResumenCompra("abc", 1L, "Concierto Rock", LocalDate.of(2026, 12, 15),
                2, new BigDecimal("25000"), new BigDecimal("50000"), LocalDateTime.now()));
        mvc.perform(json(post("/api/compras"), COMPRA))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.precioTotal").value(50000));
    }

    @Test
    void compraConCantidadCeroResponde400() throws Exception {
        mvc.perform(json(post("/api/compras"), "{\"eventoId\":1,\"cantidad\":0}")).andExpect(status().isBadRequest());
    }

    @Test
    void compraDeEventoInexistenteResponde404() throws Exception {
        when(compras.comprar(any())).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Evento no encontrado"));
        mvc.perform(json(post("/api/compras"), COMPRA)).andExpect(status().isNotFound());
    }

    @Test
    void falloDeRabbitResponde502() throws Exception {
        when(compras.comprar(any())).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Error RabbitMQ"));
        mvc.perform(json(post("/api/compras"), COMPRA)).andExpect(status().isBadGateway());
    }

    @Test
    void bodyInvalidoResponde400() throws Exception {
        mvc.perform(json(post("/api/eventos"), "{\"nombre\":\"\",\"precio\":-1}")).andExpect(status().isBadRequest());
    }

    @Test
    void inexistenteResponde404ConCuerpoDeError() throws Exception {
        when(eventos.buscar(anyLong())).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Evento no encontrado"));
        mvc.perform(conToken(get("/api/eventos/99")))
                .andExpect(status().isNotFound());
    }

    @Test
    void falloDeS3Responde502() throws Exception {
        when(eventos.crear(any())).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Error RabbitMQ"));
        mvc.perform(json(post("/api/eventos"), BODY)).andExpect(status().isBadGateway());
    }
}
