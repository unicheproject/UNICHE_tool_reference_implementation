package eu.uniche.tool.authoring.platform.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * The signed-in user of the current request, as the validated token describes them.
 *
 * <p>Two things are taken from the token and nothing else: the subject, which is the stable user id
 * to key data on, and the raw token, which is forwarded unchanged to the Catalogue so that the
 * Catalogue authorizes the real user. The token carries no rights.
 */
@Component
public class CurrentUser {

	/** The user's stable id in the realm ({@code sub}). */
	public String subject() {
		return token().getSubject();
	}

	/** The bearer token exactly as received. Never log it and never store it. */
	public String rawToken() {
		return token().getTokenValue();
	}

	private Jwt token() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
			return jwt;
		}
		// Only reachable from a route that is not protected, which would be a programming error.
		throw new IllegalStateException("No signed-in user on this request");
	}

}
