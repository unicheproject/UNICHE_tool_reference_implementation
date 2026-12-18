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

	/**
	 * {@code GET /projects/{id}} and the entries of {@code GET /organisations/{id}/projects}.
	 * @param permissions what the caller may do with the project, as the Catalogue computed it; null
	 * from a Catalogue older than its role model
	 */
	public record Project(UUID id, UUID orgId, String name, String slug, String status, boolean hasImage, Tool tool,
			Instant updatedAt, ProjectPermissions permissions) {

		/** An archived project stays visible but is not edited. */
		public boolean archived() {
			return "ARCHIVED".equals(status);
		}

		public boolean belongsTo(String toolSlug) {
			return tool != null && toolSlug.equals(tool.slug());
		}
	}

	/**
	 * The caller's rights on one project. {@code edit} covers the title, the image and the content in
	 * the tool; there is no publish right here: publication is the tool's own rule.
	 */
	public record ProjectPermissions(boolean edit, boolean delete, boolean inviteCurators) {
	}

	/** The authoring tool a project was created for. */
	public record Tool(String slug, String name) {
	}

	/**
	 * {@code GET /me/authorization}: what the caller may do, as the Catalogue resolved it.
	 * @param managedOrganisations organisations the caller manages (Organisation Manager): they see
	 * and manage every project there
	 * @param projectMemberships projects the caller curates (Project Curator)
	 * @param memberOrganisations organisations the caller is a member of (Organisation Member): they
	 * create projects there and see only the ones they created or curate; null from an older Catalogue
	 * @param ttlSeconds how long the answer may be cached
	 */
	public record Authorization(String subject, boolean platformAdmin, List<UUID> managedOrganisations,
			List<Membership> projectMemberships, List<UUID> memberOrganisations, long ttlSeconds) {

		/**
		 * Manager of the organisation, or platform admin. Such a user sees every project of the
		 * organisation, and among the platform roles only they may publish. Membership never counts.
		 */
		public boolean canManage(UUID orgId) {
			return platformAdmin || (managedOrganisations != null && managedOrganisations.contains(orgId));
		}

		/** Managers, members and platform admins may create projects in the organisation. */
		public boolean canCreateProject(UUID orgId) {
			return canManage(orgId) || (memberOrganisations != null && memberOrganisations.contains(orgId));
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
