package eu.uniche.tool.authoring.project;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import eu.uniche.tool.authoring.platform.access.ProjectContext;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueClient;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel;
import eu.uniche.tool.authoring.storage.FileStorage;

/**
 * Keeps a copy, in the tool, of what the anonymous experience app shows of a published project.
 *
 * <p>The audience has no token, and the Catalogue answers nobody without one. So the organisation
 * name and the project's image, which live in the Catalogue, are copied here by requests of
 * signed-in users: when a project is published, when its title or image changes, and when an author
 * opens a published project that changed in the Catalogue since the last copy. The title needs no
 * copy of its own: the companion row already carries it.
 */
@Component
public class PublicSnapshot {

	private final CatalogueClient catalogue;

	private final ProjectRepository projects;

	private final FileStorage storage;

	PublicSnapshot(CatalogueClient catalogue, ProjectRepository projects, FileStorage storage) {
		this.catalogue = catalogue;
		this.projects = projects;
		this.storage = storage;
	}

	/** Storage key of the public copy of a project's image. */
	public static String imageKey(UUID projectId) {
		return "public/" + projectId;
	}

	/** Copies the current organisation name and image from the Catalogue. */
	public void refresh(CatalogueModel.Project project) {
		String orgName = catalogue.organisation(project.orgId()).name();
		Optional<CatalogueModel.Image> image = project.hasImage() ? catalogue.projectImage(project.id())
				: Optional.empty();
		String key = imageKey(project.id());
		if (image.isPresent()) {
			storage.save(key, image.get().bytes());
			projects.updatePublicSnapshot(project.id(), orgName, key, image.get().contentType());
		}
		else {
			storage.delete(key);
			projects.updatePublicSnapshot(project.id(), orgName, null, null);
		}
	}

	/** Refreshes the copy when the project is published and changed in the Catalogue since. */
	public void refreshIfStale(ProjectContext context) {
		ProjectRow row = context.row();
		if (!row.published()) {
			return;
		}
		boolean stale = row.publicSyncedAt() == null || (context.catalogue().updatedAt() != null
				&& context.catalogue().updatedAt().isAfter(row.publicSyncedAt()));
		if (stale) {
			refresh(context.catalogue());
		}
	}

	/** Drops the copy of an unpublished project. */
	public void clear(UUID projectId) {
		storage.delete(imageKey(projectId));
		projects.updatePublicSnapshot(projectId, null, null, null);
	}

}
