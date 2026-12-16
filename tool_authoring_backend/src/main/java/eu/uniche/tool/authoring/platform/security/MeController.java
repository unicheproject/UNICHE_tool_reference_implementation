package eu.uniche.tool.authoring.platform.security;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Who the caller is, read from the validated token. The token proves identity only: it carries no
 * roles, and nothing here says what the caller may do.
 */
@RestController
@RequestMapping("/api/v1")
public class MeController {

	private static final String SERVICE_ACCOUNT_PREFIX = "service-account-";

	@GetMapping("/me")
	Me me(@AuthenticationPrincipal Jwt token) {
		String username = token.getClaimAsString("preferred_username");
		return new Me(token.getSubject(), username, token.getClaimAsString("email"),
				token.getClaimAsString("name"),
				username != null && username.startsWith(SERVICE_ACCOUNT_PREFIX));
	}

	/**
	 * @param subject the stable user id in the realm; the only value to key data on
	 * @param serviceAccount true when a client obtained the token for itself, not for a person
	 */
	record Me(String subject, String username, String email, String name, boolean serviceAccount) {
	}

}
