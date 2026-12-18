package eu.uniche.tool.authoring.organisation;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import eu.uniche.tool.authoring.AppProperties;
import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.platform.access.Permissions;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueClient;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel;
import eu.uniche.tool.authoring.project.ProjectController;
import eu.uniche.tool.authoring.project.ProjectRepository;
import eu.uniche.tool.authoring.project.ProjectRow;
import eu.uniche.tool.authoring.project.ProjectView;

/**
 * Organisations the signed-in user can work in, and the projects of this tool inside them.
 *
 * <p>Nothing about organisations is stored by the tool. Every answer here is the Catalogue's answer
 * for this user, narrowed to this tool's projects and enriched with the tool's own fields.
 */
@RestController
@RequestMapping("/api/v1/organisations")
public class OrganisationController {

	// The Catalogue's rule for a project slug.
	private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9-]{1,62}");

	private final CatalogueClient catalogue;

	private final Permissions permissions;

	private final ProjectRepository projects;

	private final String toolSlug;

	OrganisationController(CatalogueClient catalogue, Permissions permissions, ProjectRepository projects,
			AppProperties properties) {
		this.catalogue = catalogue;
		this.permissions = permissions;
		this.projects = projects;
		this.toolSlug = properties.tool().slug();
	}

	/**
	 * @param canManage the user manages the organisation (manager or platform admin)
	 * @param canCreateProject the user may create projects here (manager, member or platform admin).
	 * Hints for the UI; the Catalogue decides when a project is actually created.
	 */
	public record OrganisationView(UUID id, String name, String slug, boolean hasImage, boolean canManage,
			boolean canCreateProject) {
	}

	public record CreateProjectRequest(String name, String slug, String description) {
	}

	/** The organisations to choose from: exactly those the Catalogue lets this user reach. */
	@GetMapping
	List<OrganisationView> list() {
		return catalogue.organisations().stream().map(this::view).toList();
	}

	@GetMapping("/{orgId}")
	OrganisationView get(@PathVariable UUID orgId) {
		return view(catalogue.organisation(orgId));
	}

	/** The organisation's image, passed through from the Catalogue. */
	@GetMapping("/{orgId}/image")
	ResponseEntity<byte[]> image(@PathVariable UUID orgId) {
		CatalogueModel.Image image = catalogue.organisationImage(orgId)
			.orElseThrow(() -> ApiException.notFound("This organisation has no image."));
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(image.contentType()))
			.cacheControl(CacheControl.noCache().cachePrivate())
			.body(image.bytes());
	}

	/**
	 * The organisation's projects of this tool that the user can see. The list is built live from
	 * the Catalogue, so it is always complete: a project may appear here before the tool has a row
	 * for it, and it gets one when it is opened.
	 */
	@GetMapping("/{orgId}/projects")
	List<ProjectView> projects(@PathVariable UUID orgId) {
		List<CatalogueModel.Project> ours = catalogue.projects(orgId)
			.stream()
			.filter(project -> project.belongsTo(toolSlug))
			.toList();
		boolean canManage = permissions.canManage(orgId);
		List<UUID> ids = ours.stream().map(CatalogueModel.Project::id).toList();
		if (canManage) {
			// A manager sees every project of the organisation, so a row that is not in this list
			// belongs to a project deleted elsewhere. Retire it now rather than wait for a sweep.
			// Members and curators see a subset (what they created or curate), so their list proves
			// nothing about the rest and must never retire, hide or unpublish anything.
			projects.softDeleteMissing(orgId, ids);
		}
		Map<UUID, ProjectRow> rows = projects.findAll(ids)
			.stream()
			.collect(Collectors.toMap(ProjectRow::id, Function.identity()));
		return ours.stream().map(project -> ProjectView.of(project, rows.get(project.id()), canManage)).toList();
	}

	/**
	 * Creates a project in the Catalogue, for this tool, and then its companion row ("create-up").
	 * The tool slug comes from configuration, never from the request: a browser cannot create a
	 * project for another tool through this route. Managers and members of the organisation may
	 * create (the Catalogue records the creator); anyone else gets the Catalogue's 403.
	 */
	@PostMapping("/{orgId}/projects")
	@ResponseStatus(HttpStatus.CREATED)
	ProjectView create(@PathVariable UUID orgId, @RequestBody CreateProjectRequest request) {
		String name = ProjectController.requireName(request.name());
		String slug = request.slug() == null ? "" : request.slug().trim();
		if (!SLUG.matcher(slug).matches()) {
			throw ApiException.badRequest("INVALID_SLUG",
					"The slug needs 2 to 63 lower-case letters, digits or hyphens, and cannot start with a hyphen.");
		}
		CatalogueModel.Project created = catalogue.createProject(orgId, name, slug, toolSlug);
		// If this fails, nothing is lost: the project is in the Catalogue and gets its row on first
		// open. Only the description typed in the form would have to be entered again.
		ProjectRow row = projects.upsertFromCatalogue(created);
		if (request.description() != null && !request.description().isBlank()) {
			projects.updateDescription(created.id(), request.description());
			row = projects.findAll(List.of(created.id())).getFirst();
		}
		return ProjectView.of(created, row, permissions.canManage(orgId));
	}

	private OrganisationView view(CatalogueModel.Organisation organisation) {
		return new OrganisationView(organisation.id(), organisation.name(), organisation.slug(),
				organisation.hasImage(), permissions.canManage(organisation.id()),
				permissions.canCreateProject(organisation.id()));
	}

}
