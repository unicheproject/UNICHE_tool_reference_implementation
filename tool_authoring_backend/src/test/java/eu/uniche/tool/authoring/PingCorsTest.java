package eu.uniche.tool.authoring;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** The web layer only: the database is a mock, so the test needs no Postgres. */
@WebMvcTest(controllers = PingController.class,
		properties = "app.cors.allowed-origins=http://authoring.test,http://experience.test")
class PingCorsTest {

	private static final String PING = "/api/v1/ping";

	@Autowired
	private MockMvc mvc;

	@MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
	private JdbcClient jdbc;

	@BeforeEach
	void databaseAnswers() {
		when(jdbc.sql(anyString()).query(String.class).single()).thenReturn("PostgreSQL (mock)");
	}

	@Test
	void eachConfiguredOriginIsAllowed() throws Exception {
		for (String origin : new String[] { "http://authoring.test", "http://experience.test" }) {
			mvc.perform(get(PING).header(HttpHeaders.ORIGIN, origin))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin))
				.andExpect(jsonPath("$.database").value("PostgreSQL (mock)"));
		}
	}

	@Test
	void unknownOriginIsRejected() throws Exception {
		mvc.perform(get(PING).header(HttpHeaders.ORIGIN, "http://evil.test"))
			.andExpect(status().isForbidden())
			.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

	@Test
	void preflightAllowsTheAuthorizationHeader() throws Exception {
		mvc.perform(options(PING).header(HttpHeaders.ORIGIN, "http://authoring.test")
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://authoring.test"))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "authorization"));
	}

	@Test
	void requestWithoutOriginIsNotACorsRequest() throws Exception {
		mvc.perform(get(PING)).andExpect(status().isOk());
	}

}
