package eu.uniche.tool.authoring.project;

import java.io.IOException;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.platform.access.ProjectAccess;
import eu.uniche.tool.authoring.platform.access.ProjectContext;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueClient;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel;
import eu.uniche.tool.authoring.storage.ImageValidator;

/**
 * One project: its platform fields, which live in the Catalogue, and its tool fields, which live
 * here.
 *
 * <p>Each kind of change has its own route, because each goes to a different owner and has a
 * different rule:
 *
 * <pre>
 * title, image   → the Catalogue        anyone who may edit the project (managers, its curators, its
 *                                       creator while a member, admins); the Catalogue refuses others
 * description    → this tool            anyone who may edit the project (checked here)
 * publication    → this tool            managers of the organisation and admins only; checked here,
 *                                       with the Catalogue's data. Never members or curators.
 * </pre>
 *
 * Every method starts with {@link ProjectAccess}: there is no way to reach a project without the
 * access check.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class ProjectController {

	static final int MAX_NAME_LENGTH = 200;

	static final int MAX_DESCRIPTION_LENGTH = 20_000;

	private final ProjectAccess access;

	private final CatalogueClient catalogue;

	private final ProjectRepository projects;

	private final PublicSnapshot publicSnapshot;

	private final ImageValidator images;

	ProjectController(ProjectAccess access, CatalogueClient catalogue, ProjectRepository projects,
			PublicSnapshot publicSnapshot, ImageValidator images) {
		this.access = access;
		this.catalogue = catalogue;
		this.projects = projects;
		this.publicSnapshot = publicSnapshot;
		this.images = images;
	}

	public record TitleRequest(String name) {
	}

	public record DescriptionRequest(String description) {
	}

	public record PublicationRequest(Boolean published) {
	}

	/** Opens a project. This is also where a project the tool has never seen gets its row. */
	@GetMapping
	ProjectView get(@PathVariable UUID projectId) {
		ProjectContext context = access.requireProject(projectId);
		publicSnapshot.refreshIfStale(context);
		return ProjectView.of(context.catalogue(), context.row(), context.canManage());
	}

	/** Renames the project in the Catalogue, which decides who may (see the class comment). */
	@PutMapping("/title")
	ProjectView rename(@PathVariable UUID projectId, @RequestBody TitleRequest request) {
		ProjectContext context = access.requireWritable(projectId);
		String name = requireName(request.name());
		CatalogueModel.Project renamed = catalogue.renameProject(projectId, name);
		return afterCatalogueChange(context, renamed);
	}

	/** Changes the description, a field the Catalogue does not have. */
	@PutMapping("/description")
	ProjectView describe(@PathVariable UUID projectId, @RequestBody DescriptionRequest request) {
		ProjectContext context = access.requireWritable(projectId);
		String description = request.description() == null ? "" : request.description();
		if (description.length() > MAX_DESCRIPTION_LENGTH) {
			throw ApiException.badRequest("DESCRIPTION_TOO_LONG",
					"The description is longer than " + MAX_DESCRIPTION_LENGTH + " characters.");
		}
		projects.updateDescription(projectId, description);
		return reload(context);
	}

	/**
	 * Shows the project in, or hides it from, the anonymous experience app. Managers of the
	 * organisation and admins only: a member who created the project, or a curator, gets 403.
	 */
	@PutMapping("/publication")
	ProjectView publish(@PathVariable UUID projectId, @RequestBody PublicationRequest request) {
		ProjectContext context = access.requireManager(projectId);
		if (request.published() == null) {
			throw ApiException.badRequest("INVALID_REQUEST", "published is required.");
		}
		if (request.published()) {
			// Copy what the audience will see before the project becomes visible.
			publicSnapshot.refresh(context.catalogue());
		}
		projects.setPublished(projectId, request.published());
		if (!request.published()) {
			publicSnapshot.clear(projectId);
		}
		return reload(context);
	}

	/** The project's image, passed through from the Catalogue. */
	@GetMapping("/image")
	ResponseEntity<byte[]> image(@PathVariable UUID projectId) {
		access.requireProject(projectId);
		CatalogueModel.Image image = catalogue.projectImage(projectId)
			.orElseThrow(() -> ApiException.notFound("This project has no image."));
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(image.contentType()))
			// The image can be replaced at any time, so the browser must ask again.
			.cacheControl(CacheControl.noCache().cachePrivate())
			.body(image.bytes());
	}

	/** Sets or replaces the image in the Catalogue, which decides who may. */
	@PostMapping("/image")
	ProjectView setImage(@PathVariable UUID projectId, @RequestParam("file") MultipartFile file) throws IOException {
		ProjectContext context = access.requireWritable(projectId);
		byte[] bytes = file.getBytes();
		// Checked here as well, so that a wrong file fails fast and with this tool's message.
		String contentType = images.requireImage(bytes);
		CatalogueModel.Project updated = catalogue.setProjectImage(projectId, safeFilename(file), contentType, bytes);
		return afterCatalogueChange(context, updated);
	}

	/** Removes the image from the Catalogue, which decides who may. */
	@DeleteMapping("/image")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void removeImage(@PathVariable UUID projectId) {
		ProjectContext context = access.requireWritable(projectId);
		catalogue.removeProjectImage(projectId);
		access.forget(projectId);
		afterCatalogueChange(context, access.requireProject(projectId).catalogue());
	}

	/** After the Catalogue accepted a change: refresh our copy, and the public one if there is one. */
	private ProjectView afterCatalogueChange(ProjectContext before, CatalogueModel.Project updated) {
		access.forget(updated.id());
		ProjectRow row = projects.upsertFromCatalogue(updated);
		if (row.published()) {
			publicSnapshot.refresh(updated);
		}
		return ProjectView.of(updated, row, before.canManage());
	}

	private ProjectView reload(ProjectContext context) {
		ProjectRow row = projects.upsertFromCatalogue(context.catalogue());
		return ProjectView.of(context.catalogue(), row, context.canManage());
	}

	public static String requireName(String name) {
		String trimmed = name == null ? "" : name.trim();
		if (trimmed.isEmpty()) {
			throw ApiException.badRequest("NAME_REQUIRED", "A title is required.");
		}
		if (trimmed.length() > MAX_NAME_LENGTH) {
			throw ApiException.badRequest("NAME_TOO_LONG", "The title is longer than " + MAX_NAME_LENGTH + " characters.");
		}
		return trimmed;
	}

	/** The uploader's file name is display data only; keep it short and free of path separators. */
	public static String safeFilename(MultipartFile file) {
		String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
		name = name.replace('\\', '/');
		name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").trim();
		if (name.isEmpty()) {
			return "image";
		}
		return name.length() > 200 ? name.substring(name.length() - 200) : name;
	}

}
