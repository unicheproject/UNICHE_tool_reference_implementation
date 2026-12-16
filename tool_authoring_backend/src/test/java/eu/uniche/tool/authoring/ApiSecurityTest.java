package eu.uniche.tool.authoring;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import eu.uniche.tool.authoring.platform.security.MeController;
import eu.uniche.tool.authoring.platform.security.SecurityConfig;
import eu.uniche.tool.authoring.publicapi.PublicPingController;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The web layer with its real security: tokens are signed by {@link TestIdp} and validated by the
 * application's own JWT decoder. The database is a mock, so the test needs neither Postgres nor the
 * live IdP.
 */
@WebMvcTest(controllers = { MeController.class, PublicPingController.class },
		properties = { "app.cors.allowed-origins=" + ApiSecurityTest.AUTHORING + "," + ApiSecurityTest.EXPERIENCE,
				"app.catalogue.base-url=http://catalogue.test", "app.repository.base-url=http://repository.test", "app.tool.slug=test-tool" })
@Import(SecurityConfig.class)
class ApiSecurityTest {

	static final String AUTHORING = "http://authoring.test";

	static final String EXPERIENCE = "http://experience.test";

	private static final String ME = "/api/v1/me";

	private static final String PING = "/api/v1/public/ping";

	private static final TestIdp idp = new TestIdp();

	@DynamicPropertySource
	static void idpProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> TestIdp.ISSUER);
		registry.add("spring.security.oauth2.resourceserver.jwt.audiences", () -> TestIdp.AUDIENCE);
		// With the key location given, the decoder does not fetch the issuer's discovery document.
		registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", idp::jwkSetUri);
	}

	@Autowired
	private MockMvc mvc;

	@MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
	private JdbcClient jdbc;

	@BeforeEach
	void databaseAnswers() {
		when(jdbc.sql(anyString()).query(String.class).single()).thenReturn("PostgreSQL (mock)");
	}

	private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token) {
		return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
	}

	// --- protected routes ---

	@Test
	void validTokenIsAcceptedAndIdentityComesFromItsClaims() throws Exception {
		mvc.perform(withToken(get(ME), idp.userToken()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.subject").value("3f2c1d7e-0000-4000-8000-000000000001"))
			.andExpect(jsonPath("$.username").value("ada"))
			.andExpect(jsonPath("$.email").value("ada@example.test"))
			.andExpect(jsonPath("$.name").value("Ada Lovelace"))
			.andExpect(jsonPath("$.serviceAccount").value(false));
	}

	@Test
	void serviceAccountTokenIsRecognised() throws Exception {
		String token = idp.token(claims -> claims.claim("preferred_username", "service-account-some-svc"));
		mvc.perform(withToken(get(ME), token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.serviceAccount").value(true));
	}

	@Test
	void requestWithoutTokenIsUnauthorized() throws Exception {
		mvc.perform(get(ME))
			.andExpect(status().isUnauthorized())
			.andExpect(header().exists(HttpHeaders.WWW_AUTHENTICATE));
	}

	@Test
	void tokenWithoutThePlatformAudienceIsRejected() throws Exception {
		String token = idp.token(claims -> claims.audience(List.of("account", "some-other-api")));
		mvc.perform(withToken(get(ME), token)).andExpect(status().isUnauthorized());
	}

	@Test
	void tokenFromAnotherIssuerIsRejected() throws Exception {
		// The trailing slash alone makes it another issuer: the comparison is exact.
		String token = idp.token(claims -> claims.issuer(TestIdp.ISSUER + "/"));
		mvc.perform(withToken(get(ME), token)).andExpect(status().isUnauthorized());
	}

	@Test
	void expiredTokenIsRejected() throws Exception {
		String token = idp.token(claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(600))));
		mvc.perform(withToken(get(ME), token)).andExpect(status().isUnauthorized());
	}

	@Test
	void tokenSignedByAnUnknownKeyIsRejected() throws Exception {
		mvc.perform(withToken(get(ME), idp.tokenSignedByAnotherKey())).andExpect(status().isUnauthorized());
	}

	// --- public routes ---

	@Test
	void publicRouteNeedsNoToken() throws Exception {
		mvc.perform(get(PING))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.database").value("PostgreSQL (mock)"));
	}

	@Test
	void routeOutsideTheApiIsDenied() throws Exception {
		mvc.perform(get("/anything-else")).andExpect(status().isUnauthorized());
		mvc.perform(withToken(get("/anything-else"), idp.userToken())).andExpect(status().isForbidden());
	}

	// --- CORS ---

	@Test
	void eachConfiguredOriginMayReadThePublicRoute() throws Exception {
		for (String origin : new String[] { AUTHORING, EXPERIENCE }) {
			mvc.perform(get(PING).header(HttpHeaders.ORIGIN, origin))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin));
		}
	}

	@Test
	void unknownOriginIsRejected() throws Exception {
		mvc.perform(get(PING).header(HttpHeaders.ORIGIN, "http://evil.test"))
			.andExpect(status().isForbidden())
			.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

	@Test
	void preflightOfAProtectedRoutePassesWithoutAToken() throws Exception {
		mvc.perform(options(ME).header(HttpHeaders.ORIGIN, AUTHORING)
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, AUTHORING))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "authorization"));
	}

	@Test
	void unauthorizedResponseStillCarriesCorsHeaders() throws Exception {
		// Without them the frontend cannot read the 401 and cannot react by signing in again.
		mvc.perform(get(ME).header(HttpHeaders.ORIGIN, AUTHORING))
			.andExpect(status().isUnauthorized())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, AUTHORING));
	}

	@Test
	void experienceOriginIsAllowedByCorsButHasNoAccessWithoutAToken() throws Exception {
		mvc.perform(get(ME).header(HttpHeaders.ORIGIN, EXPERIENCE)).andExpect(status().isUnauthorized());
	}

}
