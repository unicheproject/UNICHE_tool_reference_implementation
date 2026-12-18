package eu.uniche.tool.authoring.platform.access;

import java.util.UUID;

import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel;
import eu.uniche.tool.authoring.project.ProjectRow;

/**
 * A project the signed-in user was just confirmed to have access to. Holding one of these is the
 * proof that the access check ran; controllers get it from {@link ProjectAccess} and from nowhere
 * else.
 *
 * @param catalogue the project as the Catalogue describes it now
 * @param row the tool's companion row, provisioned or refreshed by the check
 * @param canManage whether the user is a manager of the project's organisation or a platform admin;
 * only they publish
 */
public record ProjectContext(CatalogueModel.Project catalogue, ProjectRow row, boolean canManage) {

	/**
	 * Whether the user may edit the project: its content here, and its title and image at the
	 * Catalogue. Managers, its curators, its creator while a member, admins. From a Catalogue older
	 * than its role model (no permissions sent) the tool falls back to what it allowed before.
	 */
	public boolean canEditContent() {
		return catalogue.permissions() == null || catalogue.permissions().edit();
	}

	public UUID id() {
		return catalogue.id();
	}

	/** Archived projects are shown but not changed. */
	public boolean readOnly() {
		return catalogue.archived();
	}

}
