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
 * @param canManage whether the user is a manager of the project's organisation or a platform admin
 */
public record ProjectContext(CatalogueModel.Project catalogue, ProjectRow row, boolean canManage) {

	public UUID id() {
		return catalogue.id();
	}

	/** Archived projects are shown but not changed. */
	public boolean readOnly() {
		return catalogue.archived();
	}

}
