package eu.uniche.tool.authoring.project;

import java.util.UUID;

import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel;

/**
 * A project as the authoring frontend sees it: platform fields from the Catalogue, tool fields from
 * the companion row, and what the signed-in user may do with it.
 *
 * @param name the title; owned by the Catalogue
 * @param hasImage whether the Catalogue holds a branding image for it
 * @param description tool field
 * @param published tool field
 * @param canManage the user is a manager of the organisation or a platform admin (kept for older
 * clients; same value as {@code canPublish})
 * @param readOnly the project is archived
 * @param canEditDetails the user may change the title and the image (managers, the project's
 * curators, its creator while a member, admins)
 * @param canPublish the user may publish or unpublish (managers of the organisation and admins)
 * <p>All flags are hints for the UI; the server checks again on every request.
 */
public record ProjectView(UUID id, UUID orgId, String name, String slug, String status, boolean hasImage,
		String description, boolean published, boolean canManage, boolean readOnly, boolean canEditDetails,
		boolean canPublish) {

	/** For a project that has a companion row; {@code canManage} is the user's manager right on its org. */
	public static ProjectView of(CatalogueModel.Project project, ProjectRow row, boolean canManage) {
		// An older Catalogue sends no permissions; then only managers could rename, as before.
		boolean canEditDetails = project.permissions() != null ? project.permissions().edit() : canManage;
		return new ProjectView(project.id(), project.orgId(), project.name(), project.slug(), project.status(),
				project.hasImage(), row != null ? row.description() : "", row != null && row.published(), canManage,
				project.archived(), canEditDetails, canManage);
	}

}
