package eu.uniche.tool.authoring.platform.catalogue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The parts of the Catalogue's API responses this tool reads. Field names follow the Catalogue's
 * JSON; fields the tool does not use are left out and ignored when parsing.
 *
 * <p>Reference: https://catalogue.uniche-eccch.eu/swagger-ui/index.html
 */
public final class CatalogueModel {

	private CatalogueModel() {
	}

	/** {@code GET /organisations}, {@code GET /organisations/{id}}. */
	public record Organisation(UUID id, String name, String slug, String status, boolean hasImage) {
	}

	/** {@code GET /projects/{id}} and the entries of {@code GET /organisations/{id}/projects}. */
	public record Project(UUID id, UUID orgId, String name, String slug, String status, boolean hasImage, Tool tool,
			Instant updatedAt) {

		/** An archived project stays visible but is not edited. */
		public boolean archived() {
			return "ARCHIVED".equals(status);
		}

		public boolean belongsTo(String toolSlug) {
			return tool != null && toolSlug.equals(tool.slug());
		}
	}

	/** The authoring tool a project was created for. */
	public record Tool(String slug, String name) {
	}

	/**
	 * {@code GET /me/authorization}: what the caller may do, as the Catalogue resolved it.
	 * @param managedOrganisations organisations the caller manages; managing implies curator rights
	 * on all their projects
	 * @param projectMemberships projects the caller was given individually
	 * @param ttlSeconds how long the answer may be cached
	 */
	public record Authorization(String subject, boolean platformAdmin, List<UUID> managedOrganisations,
			List<Membership> projectMemberships, long ttlSeconds) {

		/** Managers of the organisation and platform admins may create, rename, illustrate, publish. */
		public boolean canManage(UUID orgId) {
			return platformAdmin || (managedOrganisations != null && managedOrganisations.contains(orgId));
		}
	}

	public record Membership(UUID projectId, UUID orgId, String role) {
	}

	/** Body of {@code POST /organisations/{id}/projects}. */
	public record CreateProject(String name, String slug, String toolSlug) {
	}

	/** Body of {@code PUT /projects/{id}}: the name is the only editable platform field. */
	public record RenameProject(String name) {
	}

	/** Image bytes as the Catalogue served them. */
	public record Image(byte[] bytes, String contentType) {
	}

	/** The Catalogue's error envelope. */
	record Error(String code, String message) {
	}

}
