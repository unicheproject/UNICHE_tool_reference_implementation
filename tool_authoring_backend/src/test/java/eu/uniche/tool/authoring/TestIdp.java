package eu.uniche.tool.authoring;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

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

/**
 * Stands in for Keycloak in tests: it serves a JWKS over HTTP and signs tokens with the matching
 * key, so the application's real JWT decoder runs and no network access to the live IdP is needed.
 */
final class TestIdp {

	static final String ISSUER = "https://idp.test/realms/uniche";

	static final String AUDIENCE = "uniche-platform";

	private final RSAKey key;

	private final HttpServer server;

	TestIdp() {
		try {
			this.key = new RSAKeyGenerator(2048).keyID("test-key").generate();
			byte[] jwks = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
			this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			this.server.createContext("/certs", exchange -> {
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, jwks.length);
				exchange.getResponseBody().write(jwks);
				exchange.close();
			});
			this.server.start();
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	String jwkSetUri() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/certs";
	}

	/** A token as Keycloak issues it to a signed-in user of the platform. */
	String userToken() {
		return token(claims -> {
		});
	}

	/** A user token with some claims changed, signed with the key the JWKS advertises. */
	String token(Consumer<JWTClaimsSet.Builder> changes) {
		return sign(key, changes);
	}

	/** A user token signed with a key this IdP does not advertise. */
	String tokenSignedByAnotherKey() {
		try {
			return sign(new RSAKeyGenerator(2048).keyID("test-key").generate(), claims -> {
			});
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String sign(RSAKey signingKey, Consumer<JWTClaimsSet.Builder> changes) {
		Instant now = Instant.now();
		JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().issuer(ISSUER)
			.audience(List.of(AUDIENCE, "account"))
			.subject("3f2c1d7e-0000-4000-8000-000000000001")
			.claim("azp", "ref-implementation-web")
			.claim("preferred_username", "ada")
			.claim("email", "ada@example.test")
			.claim("name", "Ada Lovelace")
			.issueTime(Date.from(now))
			.expirationTime(Date.from(now.plusSeconds(300)));
		changes.accept(claims);
		try {
			SignedJWT jwt = new SignedJWT(
					new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(), claims.build());
			jwt.sign(new RSASSASigner(signingKey));
			return jwt.serialize();
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
