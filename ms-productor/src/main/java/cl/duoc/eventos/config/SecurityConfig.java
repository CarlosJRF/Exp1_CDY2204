package cl.duoc.eventos.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.OAuth2ProtectedResourceMetadataFilter;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    /** App roles de Azure (claim "roles"); Spring los recibe como ROLE_<valor> (application.properties). */
    public static final String ROL_GESTOR = "Eventos.Gestionar";
    public static final String ROL_DESCARGA = "Tickets.Descargar";

    /**
     * Resource Server: toda petición exige un JWT válido del IDaaS (firma, emisor, audiencia y vigencia)
     * y además el rol que corresponde a la ruta: sin él responde 403.
     * Emisor y audiencia vienen de application.properties; el decoder lo crea el auto-config de Spring Boot.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .authorizeHttpRequests(a -> a
                        // El dispatch interno a /error (400/404/502 con token válido) debe conservar su cuerpo
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        // Rol de descarga: solo el ticket. Rol gestor: todo lo demás (separación estricta)
                        .requestMatchers(HttpMethod.GET, "/api/eventos/*/ticket").hasRole(ROL_DESCARGA)
                        .anyRequest().hasRole(ROL_GESTOR))
                .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))
                // API sin navegador: sin sesión ni CSRF
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(c -> c.disable());
        DefaultSecurityFilterChain cadena = http.build();
        // Spring Security 7 publica sin autenticación /.well-known/oauth-protected-resource y no ofrece cómo
        // desactivarlo: se quita su filtro para que ninguna ruta quede pública
        cadena.getFilters().removeIf(f -> f instanceof OAuth2ProtectedResourceMetadataFilter);
        return cadena;
    }
}
