package eu.uniche.tool.authoring.platform.access;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import eu.uniche.tool.authoring.AppProperties;
import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueClient;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueException;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel;
import eu.uniche.tool.authoring.platform.security.CurrentUser;
import eu.uniche.tool.authoring.project.ProjectRepository;
import eu.uniche.tool.authoring.project.ProjectRow;

/**
 * The access check of the tool. Every project-scoped request starts here.
 *
 * <p>One call to the Catalogue, made with the user's own token, does three jobs:
 *
 * <ol>
 * <li><b>Authorization.</b> {@code GET /projects/{id}} succeeding means the user may work on the
 * project. The tool applies no rule of its own.
 * <li><b>Lazy provisioning.</b> On success the companion row is created or refreshed. A project
 * created in the Portal a minute ago works here on first open, with nothing registered in advance.
 * <li><b>Lazy deletion.</b> A 404 means "no access, or it is gone", and for this user it is "not
 * found" either way. Whether the companion row is retired depends on who asked: see
 * {@code retireIfGone}.
 * </ol>
 *
 * <p>A project that belongs to another tool is "not found" too, even if the user can see it.
 */
@Component
public class ProjectAccess {

	// A page showing a project loads several resources at once (the project, its image, each asset).
	// Remembering a positive answer for a few seconds keeps that burst to one Catalogue call. It is
	// short on purpose: it is also how long a revoked right keeps working.
	private static final Duration CACHE = Duration.ofSeconds(5);

	private record Key(String subject, UUID projectId) {
	}

	private record Cached(CatalogueModel.Project project, Instant expires) {
	}

	private final Map<Key, Cached> cache = new ConcurrentHashMap<>();

	private final CatalogueClient catalogue;

	private final ProjectRepository projects;

	private final Permissions permissions;

	private final CurrentUser currentUser;

	private final String toolSlug;

	ProjectAccess(CatalogueClient catalogue, ProjectRepository projects, Permissions permissions,
			CurrentUser currentUser, AppProperties properties) {
		this.catalogue = catalogue;
		this.projects = projects;
		this.permissions = permissions;
		this.currentUser = currentUser;
		this.toolSlug = properties.tool().slug();
	}

	/**
	 * Confirms that the signed-in user may work on the project and returns it.
	 * @throws ApiException 404 when the user has no access, the project is gone or it is not this
	 * tool's; 401 or 503 when the Catalogue did not accept the token or could not be asked
	 */
	public ProjectContext requireProject(UUID projectId) {
		CatalogueModel.Project project = fetch(projectId);
		if (!project.belongsTo(toolSlug)) {
			throw notFound();
		}
		ProjectRow row = projects.upsertFromCatalogue(project);
		return new ProjectContext(project, row, permissions.canManage(project.orgId()));
	}

	/**
	 * As {@link #requireProject}, the project must be open for changes, and the user must have the
	 * edit right on it (the Catalogue's {@code permissions.edit}; today every role that can see a
	 * project may edit it). For Catalogue operations (rename, image) the Catalogue checks again.
	 */
	public ProjectContext requireWritable(UUID projectId) {
		ProjectContext context = requireProject(projectId);
		if (context.readOnly()) {
			throw ApiException.conflict("PROJECT_ARCHIVED", "This project is archived and cannot be changed.");
		}
		if (!context.canEditContent()) {
			throw ApiException.forbidden("You cannot edit this project.");
		}
		return context;
	}

	/**
	 * As {@link #requireWritable}, and the user must be a manager of the organisation or an admin.
	 * Used for publication, which is the tool's own data, so the Catalogue cannot refuse it on our
	 * behalf. Among the platform roles only a manager publishes: a member (even the project's
	 * creator) and a curator do not.
	 */
	public ProjectContext requireManager(UUID projectId) {
		ProjectContext context = requireWritable(projectId);
		if (!context.canManage()) {
			throw ApiException.forbidden("Only a manager of the organisation can do this.");
		}
		return context;
	}

	/** Call after changing the project in the Catalogue, so the next read sees the change. */
	public void forget(UUID projectId) {
		cache.remove(new Key(currentUser.subject(), projectId));
	}

	private CatalogueModel.Project fetch(UUID projectId) {
		Key key = new Key(currentUser.subject(), projectId);
		Instant now = Instant.now();
		Cached cached = cache.get(key);
		if (cached != null && cached.expires().isAfter(now)) {
			return cached.project();
		}
		try {
			CatalogueModel.Project project = catalogue.project(projectId);
			cache.put(key, new Cached(project, now.plus(CACHE)));
			cache.values().removeIf(entry -> entry.expires().isBefore(now));
			return project;
		}
		catch (CatalogueException ex) {
			if (ex.isNotFound()) {
				cache.remove(key);
				retireIfGone(projectId);
				throw notFound();
			}
			throw ex;
		}
	}

	/**
	 * Retires the companion row of a project the Catalogue answered 404 for, but only when that 404
	 * can only mean "deleted".
	 *
	 * <p>The Catalogue gives the same 404 for a deleted project and for one the caller may not see.
	 * The row is shared state: it holds the publication flag the whole audience depends on. If any
	 * 404 retired it, a signed-in user without access could take someone else's project offline just
	 * by asking for its id. A manager of the organisation, or a platform admin, sees every project of
	 * the organisation, so for them the 404 leaves one explanation. Anyone else gets "not found" and
	 * the row stays. That includes an organisation member: they see only the projects they created or
	 * curate, so membership must never be treated as management here.
	 */
	private void retireIfGone(UUID projectId) {
		projects.findOrgId(projectId).filter(permissions::canManage).ifPresent(orgId -> projects.softDelete(projectId));
	}

	private static ApiException notFound() {
		return ApiException.notFound("Project not found.");
	}

}
