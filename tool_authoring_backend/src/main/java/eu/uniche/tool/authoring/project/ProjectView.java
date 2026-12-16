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
 * @param canManage the user may rename, change the image and publish (manager of the organisation
 * or platform admin). A hint for the UI; the server checks again on every request.
 * @param readOnly the project is archived
 */
public record ProjectView(UUID id, UUID orgId, String name, String slug, String status, boolean hasImage,
		String description, boolean published, boolean canManage, boolean readOnly) {

	/** For a project that has a companion row. */
	public static ProjectView of(CatalogueModel.Project project, ProjectRow row, boolean canManage) {
		return new ProjectView(project.id(), project.orgId(), project.name(), project.slug(), project.status(),
				project.hasImage(), row != null ? row.description() : "", row != null && row.published(), canManage,
				project.archived());
	}

}
