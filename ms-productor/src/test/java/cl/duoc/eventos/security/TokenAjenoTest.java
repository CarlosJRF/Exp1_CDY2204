package cl.duoc.eventos.security;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

/** US3: tokens bien formados pero que no corresponden a este servicio se rechazan con 401. */
class TokenAjenoTest extends JwtTestSupport {

    private static final String OTRO_TENANT = "https://login.microsoftonline.com/00000000-0000-0000-0000-000000000000/v2.0";
    private static final String OTRA_AUDIENCIA = "00000000-0000-0000-0000-000000000000";

    private void esperarTokenInvalido(JWTClaimsSet claims, RSAKey clave) throws Exception {
        mvc.perform(get("/api/eventos").header(HttpHeaders.AUTHORIZATION, bearer(token(claims, clave))))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")));
    }

    @AfterEach
    void sinLlamadasAlServicio() {
        verifyNoInteractions(eventos, compras);
    }

    @Test
    void expirado() throws Exception {
        // 5 minutos: supera la tolerancia de reloj de 60 s
        esperarTokenInvalido(claimsValidos().expirationTime(Date.from(Instant.now().minusSeconds(300))).build(), CLAVE);
    }

    @Test
    void aunNoVigente() throws Exception {
        esperarTokenInvalido(claimsValidos().notBeforeTime(Date.from(Instant.now().plusSeconds(300))).build(), CLAVE);
    }

    @Test
    void otroEmisor() throws Exception {
        esperarTokenInvalido(claimsValidos().issuer(OTRO_TENANT).build(), CLAVE);
    }

    @Test
    void otraAudiencia() throws Exception {
        esperarTokenInvalido(claimsValidos().audience(OTRA_AUDIENCIA).build(), CLAVE);
    }

    @Test
    void firmadoConOtraClave() throws Exception {
        esperarTokenInvalido(claimsValidos().build(), CLAVE_AJENA);
    }
}
