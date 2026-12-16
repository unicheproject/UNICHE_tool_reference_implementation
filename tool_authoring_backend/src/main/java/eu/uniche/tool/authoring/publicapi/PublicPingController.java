package eu.uniche.tool.authoring.publicapi;

import java.time.Instant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Anonymous connectivity check for the whole chain: browser, Traefik, this backend, the database.
 * It asks the database for its version so that an answer proves the last hop too.
 */
@RestController
@RequestMapping("/api/v1/public")
public class PublicPingController {

	private final JdbcClient jdbc;

	private final String service;

	PublicPingController(JdbcClient jdbc, @Value("${spring.application.name}") String service) {
		this.jdbc = jdbc;
		this.service = service;
	}

	@GetMapping("/ping")
	Ping ping() {
		String database = jdbc.sql("select version()").query(String.class).single();
		return new Ping(service, Instant.now(), database);
	}

	record Ping(String service, Instant time, String database) {
	}

}
