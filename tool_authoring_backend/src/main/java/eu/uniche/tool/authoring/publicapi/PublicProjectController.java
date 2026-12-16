package eu.uniche.tool.authoring.publicapi;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import eu.uniche.tool.authoring.asset.AssetRepository;
import eu.uniche.tool.authoring.asset.AssetRow;
import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.project.ProjectRepository;
import eu.uniche.tool.authoring.project.ProjectRow;
import eu.uniche.tool.authoring.storage.FileStorage;

/**
 * What the anonymous experience app reads: published projects, read-only.
 *
 * <p>There is no user here, so there is no token to forward and <b>no call to the Catalogue</b>.
 * Everything comes from the tool's own database and storage, including the copies of the
 * organisation name and the image that signed-in users left there
 * ({@link eu.uniche.tool.authoring.project.PublicSnapshot}). The only gate is the publication flag:
 * every query goes through {@code findPublished}, so an unpublished or deleted project does not
 * exist as far as these routes are concerned.
 */
@RestController
@RequestMapping("/api/v1/public/projects")
public class PublicProjectController {

	// Short, so that unpublishing or replacing an image shows up soon in every browser.
	private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofMinutes(1)).cachePublic();

	private final ProjectRepository projects;

	private final AssetRepository assets;

	private final FileStorage storage;

	PublicProjectController(ProjectRepository projects, AssetRepository assets, FileStorage storage) {
		this.projects = projects;
		this.assets = assets;
		this.storage = storage;
	}

	public record PublicProjectSummary(UUID id, String name, String organisation, boolean hasImage) {

		static PublicProjectSummary of(ProjectRow row) {
			return new PublicProjectSummary(row.id(), row.name(), row.publicOrgName(), row.publicImageKey() != null);
		}
	}

	public record PublicAsset(UUID id, String filename) {
	}

	public record PublicProject(UUID id, String name, String organisation, boolean hasImage, String description,
			List<PublicAsset> assets) {
	}

	@GetMapping
	List<PublicProjectSummary> list() {
		return projects.findPublished().stream().map(PublicProjectSummary::of).toList();
	}

	@GetMapping("/{projectId}")
	PublicProject get(@PathVariable UUID projectId) {
		ProjectRow row = published(projectId);
		List<PublicAsset> publicAssets = assets.findByProject(projectId)
			.stream()
			.map(asset -> new PublicAsset(asset.id(), asset.originalFilename()))
			.toList();
		return new PublicProject(row.id(), row.name(), row.publicOrgName(), row.publicImageKey() != null,
				row.description(), publicAssets);
	}

	@GetMapping("/{projectId}/image")
	ResponseEntity<byte[]> image(@PathVariable UUID projectId) {
		ProjectRow row = published(projectId);
		if (row.publicImageKey() == null) {
			throw notFound();
		}
		byte[] bytes = storage.load(row.publicImageKey()).orElseThrow(PublicProjectController::notFound);
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(row.publicImageContentType()))
			.cacheControl(CACHE)
			.body(bytes);
	}

	@GetMapping("/{projectId}/assets/{assetId}/content")
	ResponseEntity<byte[]> asset(@PathVariable UUID projectId, @PathVariable UUID assetId) {
		published(projectId);
		AssetRow asset = assets.find(projectId, assetId).orElseThrow(PublicProjectController::notFound);
		byte[] bytes = storage.load(asset.storageKey()).orElseThrow(PublicProjectController::notFound);
		return ResponseEntity.ok().contentType(MediaType.parseMediaType(asset.contentType())).cacheControl(CACHE).body(bytes);
	}

	private ProjectRow published(UUID projectId) {
		return projects.findPublished(projectId).orElseThrow(PublicProjectController::notFound);
	}

	private static ApiException notFound() {
		return ApiException.notFound("Not found.");
	}

}
