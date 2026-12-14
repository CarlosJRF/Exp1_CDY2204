package cl.duoc.eventos.security;

import cl.duoc.eventos.config.SecurityConfig;
import cl.duoc.eventos.controller.CompraController;
import cl.duoc.eventos.controller.EventoController;
import cl.duoc.eventos.service.CompraService;
import cl.duoc.eventos.service.EventoService;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Base de las pruebas de seguridad: firma tokens con una clave RSA local y publica su JWKS en un
 * servidor HTTP del JDK. Emisor y audiencia se toman de application.properties (los de producción).
 */
@WebMvcTest({EventoController.class, CompraController.class})
@Import(SecurityConfig.class)
abstract class JwtTestSupport {

    static final String EMISOR = "https://login.microsoftonline.com/148bf1e2-8f3d-4711-827a-a9e38d974d65/v2.0";
    static final String AUDIENCIA = "4136d298-a33e-4e61-b0e7-56bdff1ba567";

    static final RSAKey CLAVE;
    static final RSAKey CLAVE_AJENA;
    static final HttpServer JWKS;

    static {
        try {
            CLAVE = new RSAKeyGenerator(2048).keyID("clave-test").generate();
            CLAVE_AJENA = new RSAKeyGenerator(2048).keyID("clave-test").generate();
            byte[] jwks = new JWKSet(CLAVE.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            JWKS = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            JWKS.createContext("/keys", ex -> {
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(200, jwks.length);
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(jwks);
                }
            });
            JWKS.start();
        } catch (JOSEException | IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void jwkSetUri(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://localhost:" + JWKS.getAddress().getPort() + "/keys");
    }

    @Autowired
    protected MockMvc mvc;

    @MockitoBean
    protected EventoService eventos;

    @MockitoBean
    protected CompraService compras;

    /** Claims de un token válido: emisor y audiencia del tenant, vigente por 5 minutos. */
    static JWTClaimsSet.Builder claimsValidos() {
        Instant ahora = Instant.now();
        return new JWTClaimsSet.Builder()
                .issuer(EMISOR)
                .audience(AUDIENCIA)
                .subject("cliente-test")
                .issueTime(Date.from(ahora))
                .expirationTime(Date.from(ahora.plusSeconds(300)));
    }

    static String token(JWTClaimsSet claims, RSAKey clave) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(clave.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(clave));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Token válido con el rol gestor (Eventos.Gestionar): el que usa el cliente principal. */
    static String tokenValido() {
        return tokenConRoles(SecurityConfig.ROL_GESTOR);
    }

    /** Token válido con los app roles indicados en el claim "roles" (sin argumentos: sin roles). */
    static String tokenConRoles(String... roles) {
        JWTClaimsSet.Builder claims = claimsValidos();
        if (roles.length > 0) {
            claims.claim("roles", java.util.List.of(roles));
        }
        return token(claims.build(), CLAVE);
    }

    static String bearer(String token) {
        return "Bearer " + token;
    }
}
