package eu.uniche.tool.authoring.platform.security;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * The backend is an OAuth2 resource server: it validates the bearer token the authoring frontend
 * sends and never takes part in the login. Signature, issuer, expiry and audience are checked by the
 * JWT decoder that Spring Boot builds from {@code spring.security.oauth2.resourceserver.jwt.*}.
 *
 * <p>Routes are protected unless declared public. The whole anonymous surface of the API is the
 * {@code /api/v1/public/} prefix, which is what the experience frontend calls.
 */
@Configuration
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		return http
			// CORS runs before authentication: a preflight carries no token and must not get a 401.
			.cors(Customizer.withDefaults())
			// Stateless bearer-token API without cookies: nothing for CSRF to protect.
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(requests -> requests
				.requestMatchers("/actuator/health/**").permitAll()
				.requestMatchers("/api/v1/public/**").permitAll()
				.requestMatchers("/api/v1/**").authenticated()
				.anyRequest().denyAll())
			.oauth2ResourceServer(server -> server.jwt(Customizer.withDefaults()))
			.build();
	}

	/**
	 * Both frontends are served from other origins than this API, so the browser only lets them read
	 * a response that names their origin. The allow-list is exact origins from configuration, without
	 * a wildcard. It says which pages may read responses, not who is signed in: the experience origin
	 * is allowed here and still cannot use a protected route, because it has no token.
	 */
	@Bean
	CorsConfigurationSource corsConfigurationSource(
			@Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOrigins(allowedOrigins);
		cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
		cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
		cors.setMaxAge(3600L);
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/api/**", cors);
		return source;
	}

}
