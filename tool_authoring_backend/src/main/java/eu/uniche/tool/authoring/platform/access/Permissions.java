package eu.uniche.tool.authoring.platform.access;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import eu.uniche.tool.authoring.platform.catalogue.CatalogueClient;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.Authorization;
import eu.uniche.tool.authoring.platform.security.CurrentUser;

/**
 * The signed-in user's organisation-level rights: manager (or platform admin), and whether they may
 * create projects (managers and members).
 *
 * <p>The answer always comes from the Catalogue's {@code GET /me/authorization}, never from the
 * token. It is used to tell the UI which controls to offer, and to enforce the rules the Catalogue
 * cannot enforce for us because the data is the tool's own: only a manager of the organisation (or
 * an admin) publishes a project — a member, even the project's creator, and a curator do not; and
 * only a manager's list is complete enough to retire rows of projects deleted elsewhere.
 *
 * <p>The Catalogue says how long its answer may be cached ({@code ttlSeconds}, under a minute). That
 * is also how long a revoked right keeps working here.
 */
@Component
public class Permissions {

	private static final Duration MAX_CACHE = Duration.ofSeconds(60);

	private record Cached(Authorization authorization, Instant expires) {
	}

	private final Map<String, Cached> cache = new ConcurrentHashMap<>();

	private final CatalogueClient catalogue;

	private final CurrentUser currentUser;

	Permissions(CatalogueClient catalogue, CurrentUser currentUser) {
		this.catalogue = catalogue;
		this.currentUser = currentUser;
	}

	/** Manager of the organisation or platform admin: sees all its projects, may publish. */
	public boolean canManage(UUID orgId) {
		return authorization().canManage(orgId);
	}

	/** Manager or member of the organisation, or platform admin: may create projects there. */
	public boolean canCreateProject(UUID orgId) {
		return authorization().canCreateProject(orgId);
	}

	private Authorization authorization() {
		String subject = currentUser.subject();
		Instant now = Instant.now();
		Cached cached = cache.get(subject);
		if (cached != null && cached.expires().isAfter(now)) {
			return cached.authorization();
		}
		Authorization fresh = catalogue.authorization();
		Duration ttl = Duration.ofSeconds(Math.max(0, fresh.ttlSeconds()));
		cache.put(subject, new Cached(fresh, now.plus(ttl.compareTo(MAX_CACHE) > 0 ? MAX_CACHE : ttl)));
		// Keep the map from growing with users who never return.
		cache.values().removeIf(entry -> entry.expires().isBefore(now));
		return fresh;
	}

}
