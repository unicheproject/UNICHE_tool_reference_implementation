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
import eu.uniche.tool.authoring.asset.AssetRow.Attribution;
import eu.uniche.tool.authoring.asset.AssetRow.Thumbnail;
import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.platform.access.ProjectAccess;
import eu.uniche.tool.authoring.platform.security.CurrentUser;
import eu.uniche.tool.authoring.project.ProjectController;
import eu.uniche.tool.authoring.storage.FileStorage;

/**
 * The assets an author attaches to a project: images, and other kinds listed in {@link AssetKinds}.
 * They are the tool's own content: the Catalogue knows nothing about them, and anyone with access
 * to the project may add and remove them.
 *
 * <p>An asset is always addressed through its project, and the project goes through the access
 * check first. Knowing an asset id is therefore never enough to read it.
 *
 * <p>This controller works without the UNICHE Repository. Assets that are linked to it are listed,
 * served and removed here like any other; what does talk to the Repository is in
 * {@link RepositoryAssetController}.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/assets")
public class AssetController {

	private final ProjectAccess access;

	private final AssetRepository assets;

	private final FileStorage storage;

	private final AssetKinds kinds;

	private final CurrentUser currentUser;

	private final int maxPerProject;

	AssetController(ProjectAccess access, AssetRepository assets, FileStorage storage, AssetKinds kinds,
			CurrentUser currentUser, AppProperties properties) {
		this.access = access;
		this.assets = assets;
		this.storage = storage;
		this.kinds = kinds;
		this.currentUser = currentUser;
		this.maxPerProject = properties.assets().maxPerProject();
	}

	/**
	 * What the frontend needs to list an asset; the bytes are fetched from {@code /content} and
	 * {@code /thumbnail}.
	 *
	 * @param repository the link to the UNICHE Repository, or null when there is none
	 */
	public record AssetView(UUID id, String kind, String filename, String contentType, long sizeBytes,
			Instant createdAt, boolean hasThumbnail, LinkView repository, PendingExportView pendingExport) {

		public static AssetView of(AssetRow row, String currentSubject) {
			return new AssetView(row.id(), row.kind(), row.originalFilename(), row.contentType(), row.sizeBytes(),
					row.createdAt(), row.thumbnail() != null, LinkView.of(row, currentSubject), PendingExportView.of(row));
		}
	}

	/**
	 * @param direction {@code imported} or {@code exported}
	 * @param linkedByYou whether the current user made the import or export; the subject itself is
	 * not sent to the browser
	 */
	public record LinkView(String assetId, String direction, Instant linkedAt, boolean linkedByYou,
			Attribution attribution) {

		static LinkView of(AssetRow row, String currentSubject) {
			if (row.link() == null) {
				return null;
			}
			return new LinkView(row.link().assetId(), row.link().direction(), row.link().linkedAt(),
					row.link().linkedBy().equals(currentSubject), row.link().attribution());
		}
	}

	/**
	 * An export of this asset was started and did not finish. It may or may not have created the
	 * asset at the Repository; the next export resumes it with these values, and only these. Null
	 * otherwise.
	 *
	 * @param title the title it was started with (English if there is one)
	 * @param visibility {@code private} or {@code public}
	 */
	public record PendingExportView(String title, String visibility, Instant startedAt) {

		static PendingExportView of(AssetRow row) {
			if (!row.exportUnfinished() || row.exportRequest() == null) {
				return null;
			}
			AssetRow.ExportRequest request = row.exportRequest();
			return new PendingExportView(RepositoryMetadata.title(request.metadata()), request.visibility(),
					request.startedAt());
		}
	}

	/** Storage key of an asset: derived from ids only, never from the uploaded file name. */
	static String storageKey(UUID projectId, UUID assetId) {
		return "projects/" + projectId + "/" + assetId;
	}

	static String thumbnailKey(UUID projectId, UUID assetId) {
		return storageKey(projectId, assetId) + "-thumbnail";
	}

	/** Refuses one more asset when the project is full. */
	void requireRoom(UUID projectId) {
		if (assets.count(projectId) >= maxPerProject) {
			throw ApiException.conflict("TOO_MANY_ASSETS",
					"A project can hold at most " + maxPerProject + " assets. Remove one first.");
		}
	}

	@GetMapping
	List<AssetView> list(@PathVariable UUID projectId) {
		access.requireProject(projectId);
		String subject = currentUser.subject();
		return assets.findByProject(projectId).stream().map(row -> AssetView.of(row, subject)).toList();
	}

	/**
	 * Upload from the user's computer.
	 *
	 * @param kind which kind of asset this is; an image when the part is absent
	 * @param thumbnail the preview image, for a kind that requires one
	 */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	AssetView upload(@PathVariable UUID projectId, @RequestParam("file") MultipartFile file,
			@RequestParam(name = "kind", defaultValue = AssetKinds.IMAGE) String kind,
			@RequestParam(name = "thumbnail", required = false) MultipartFile thumbnail) throws IOException {
		access.requireWritable(projectId);
		requireRoom(projectId);
		AssetKinds.Kind assetKind = kinds.require(kind);
		byte[] bytes = file.getBytes();
		String contentType = kinds.validate(assetKind, bytes);
		byte[] thumbnailBytes = null;
		String thumbnailType = null;
		if (assetKind.requiresThumbnail()) {
			// The tool does not render previews: for a 3D model the user supplies the image.
			if (thumbnail == null || thumbnail.isEmpty()) {
				throw ApiException.badRequest("THUMBNAIL_REQUIRED",
						"A " + assetKind.label() + " needs a thumbnail image. Choose one and upload again.");
			}
			thumbnailBytes = thumbnail.getBytes();
			thumbnailType = kinds.validate(kinds.thumbnailKind(), thumbnailBytes);
		}
		UUID id = UUID.randomUUID();
		return AssetView.of(store(projectId, id, assetKind, ProjectController.safeFilename(file), bytes, contentType,
				thumbnailBytes, thumbnailType, null), currentUser.subject());
	}

	/**
	 * Stores bytes and row of a new asset, whether it was uploaded or imported.
	 *
	 * <p>Bytes first, then the row: a failure in between leaves unreferenced files, which are
	 * removed again here, rather than a listed asset without content.
	 */
	AssetRow store(UUID projectId, UUID id, AssetKinds.Kind kind, String filename, byte[] bytes, String contentType,
			byte[] thumbnailBytes, String thumbnailType, AssetRow.RepositoryLink link) {
		Thumbnail thumbnail = thumbnailBytes == null ? null
				: new Thumbnail(thumbnailKey(projectId, id), thumbnailType, thumbnailBytes.length);
		AssetRow row = new AssetRow(id, projectId, kind.name(), storageKey(projectId, id), filename, contentType,
				bytes.length, currentUser.subject(), Instant.now(), thumbnail, link, null, null);
		storage.save(row.storageKey(), bytes);
		if (thumbnail != null) {
			storage.save(thumbnail.storageKey(), thumbnailBytes);
		}
		try {
			assets.insert(row);
		}
		catch (RuntimeException ex) {
			removeFiles(row);
			throw ex;
		}
		return row;
	}

	@GetMapping("/{assetId}/content")
	ResponseEntity<byte[]> content(@PathVariable UUID projectId, @PathVariable UUID assetId) {
		access.requireProject(projectId);
		AssetRow row = require(projectId, assetId);
		return bytes(row.storageKey(), row.contentType());
	}

	/** The preview image of an asset that has one (a 3D model). */
	@GetMapping("/{assetId}/thumbnail")
	ResponseEntity<byte[]> thumbnail(@PathVariable UUID projectId, @PathVariable UUID assetId) {
		access.requireProject(projectId);
		AssetRow row = require(projectId, assetId);
		if (row.thumbnail() == null) {
			throw ApiException.notFound("This asset has no thumbnail.");
		}
		return bytes(row.thumbnail().storageKey(), row.thumbnail().contentType());
	}

	/**
	 * Removes the asset from the project: row and bytes, in the tool. <b>Nothing is deleted at the
	 * UNICHE Repository</b>, whether the asset was imported from it (it is not ours) or exported to
	 * it (other tools may be using it by now). There is no Repository call here at all.
	 */
	@DeleteMapping("/{assetId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID projectId, @PathVariable UUID assetId) {
		access.requireWritable(projectId);
		assets.find(projectId, assetId).ifPresent(row -> {
			// Row first, then bytes: the asset disappears from the project even if the file removal
			// fails, and what is left is again only an unreferenced file.
			assets.delete(projectId, assetId);
			removeFiles(row);
		});
	}

	AssetRow require(UUID projectId, UUID assetId) {
		return assets.find(projectId, assetId).orElseThrow(() -> ApiException.notFound("Asset not found."));
	}

	private void removeFiles(AssetRow row) {
		storage.delete(row.storageKey());
		if (row.thumbnail() != null) {
			storage.delete(row.thumbnail().storageKey());
		}
	}

	private ResponseEntity<byte[]> bytes(String key, String contentType) {
		byte[] bytes = storage.load(key).orElseThrow(() -> ApiException.notFound("Asset not found."));
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(contentType))
			// An asset never changes under its id, so the browser may keep it for this user.
			.cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
			.body(bytes);
	}

}
