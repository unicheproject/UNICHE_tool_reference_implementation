package eu.uniche.tool.authoring.asset;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import eu.uniche.tool.authoring.AppProperties;
import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.platform.access.ProjectAccess;
import eu.uniche.tool.authoring.platform.security.CurrentUser;
import eu.uniche.tool.authoring.project.ProjectController;
import eu.uniche.tool.authoring.storage.FileStorage;
import eu.uniche.tool.authoring.storage.ImageValidator;

/**
 * The images an author attaches to a project. They are the tool's own content: the Catalogue knows
 * nothing about them, and anyone with access to the project may add and remove them.
 *
 * <p>An asset is always addressed through its project, and the project goes through the access
 * check first. Knowing an asset id is therefore never enough to read it.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/assets")
public class AssetController {

	private final ProjectAccess access;

	private final AssetRepository assets;

	private final FileStorage storage;

	private final ImageValidator images;

	private final CurrentUser currentUser;

	private final int maxPerProject;

	AssetController(ProjectAccess access, AssetRepository assets, FileStorage storage, ImageValidator images,
			CurrentUser currentUser, AppProperties properties) {
		this.access = access;
		this.assets = assets;
		this.storage = storage;
		this.images = images;
		this.currentUser = currentUser;
		this.maxPerProject = properties.assets().maxPerProject();
	}

	/** What the frontend needs to list an asset; the bytes are fetched from {@code /content}. */
	public record AssetView(UUID id, String filename, String contentType, long sizeBytes, Instant createdAt) {

		public static AssetView of(AssetRow row) {
			return new AssetView(row.id(), row.originalFilename(), row.contentType(), row.sizeBytes(), row.createdAt());
		}
	}

	/** Storage key of an asset: derived from ids only, never from the uploaded file name. */
	static String storageKey(UUID projectId, UUID assetId) {
		return "projects/" + projectId + "/" + assetId;
	}

	@GetMapping
	List<AssetView> list(@PathVariable UUID projectId) {
		access.requireProject(projectId);
		return assets.findByProject(projectId).stream().map(AssetView::of).toList();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	AssetView upload(@PathVariable UUID projectId, @RequestParam("file") MultipartFile file) throws IOException {
		access.requireWritable(projectId);
		if (assets.count(projectId) >= maxPerProject) {
			throw ApiException.conflict("TOO_MANY_ASSETS",
					"A project can hold at most " + maxPerProject + " assets. Remove one first.");
		}
		byte[] bytes = file.getBytes();
		String contentType = images.requireImage(bytes);
		UUID id = UUID.randomUUID();
		AssetRow row = new AssetRow(id, projectId, storageKey(projectId, id), ProjectController.safeFilename(file),
				contentType, bytes.length, currentUser.subject(), Instant.now());
		// Bytes first, then the row: a failure in between leaves an unreferenced file, which is
		// harmless, rather than a listed asset without content.
		storage.save(row.storageKey(), bytes);
		assets.insert(row);
		return AssetView.of(row);
	}

	@GetMapping("/{assetId}/content")
	ResponseEntity<byte[]> content(@PathVariable UUID projectId, @PathVariable UUID assetId) {
		access.requireProject(projectId);
		AssetRow row = assets.find(projectId, assetId).orElseThrow(() -> ApiException.notFound("Asset not found."));
		byte[] bytes = storage.load(row.storageKey()).orElseThrow(() -> ApiException.notFound("Asset not found."));
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(row.contentType()))
			// An asset never changes under its id, so the browser may keep it for this user.
			.cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
			.body(bytes);
	}

	@DeleteMapping("/{assetId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID projectId, @PathVariable UUID assetId) {
		access.requireWritable(projectId);
		assets.find(projectId, assetId).ifPresent(row -> {
			// Row first, then bytes: the asset disappears from the project even if the file removal
			// fails, and what is left is again only an unreferenced file.
			assets.delete(projectId, assetId);
			storage.delete(row.storageKey());
		});
	}

}
