package eu.uniche.tool.authoring.asset;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.JsonNode;

import eu.uniche.tool.authoring.asset.AssetController.AssetView;
import eu.uniche.tool.authoring.asset.AssetRow.Attribution;
import eu.uniche.tool.authoring.asset.AssetRow.ExportRequest;
import eu.uniche.tool.authoring.asset.AssetRow.RepositoryLink;
import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.common.Sha256;
import eu.uniche.tool.authoring.platform.access.ProjectAccess;
import eu.uniche.tool.authoring.platform.repository.RepositoryClient;
import eu.uniche.tool.authoring.platform.repository.RepositoryException;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Asset;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Download;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.ExternalId;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.FileInfo;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Page;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Upload;
import eu.uniche.tool.authoring.platform.security.CurrentUser;
import eu.uniche.tool.authoring.storage.FileStorage;

/**
 * Everything between a project's assets and the UNICHE Repository: search, import, the live
 * details of a linked asset, and export.
 *
 * <p>The browser never calls the Repository; it calls these routes, and they call the Repository
 * with the user's own token ({@link RepositoryClient}). Every route sits under a project and goes
 * through the access check first, although the Repository itself knows no projects: no route skips
 * the check, and a signed-in user without any project cannot use this tool as a way into the
 * Repository.
 *
 * <p>A project asset is always a <b>local copy</b>. Import copies bytes in, export copies bytes out,
 * and afterwards the two sides are connected only by the link recorded on the row
 * ({@link AssetRow.RepositoryLink}).
 *
 * <p>Not here: editing the Repository asset's metadata (a new version). It waits until the
 * Repository's ownership rules are settled; see docs/repository_integration.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class RepositoryAssetController {

	private final ProjectAccess access;

	private final RepositoryClient repository;

	private final AssetRepository assets;

	private final AssetController assetController;

	private final AssetKinds kinds;

	private final FileStorage storage;

	private final CurrentUser currentUser;

	RepositoryAssetController(ProjectAccess access, RepositoryClient repository, AssetRepository assets,
			AssetController assetController, AssetKinds kinds, FileStorage storage, CurrentUser currentUser) {
		this.access = access;
		this.repository = repository;
		this.assets = assets;
		this.assetController = assetController;
		this.kinds = kinds;
		this.storage = storage;
		this.currentUser = currentUser;
	}

	// ------------------------------------------------------------------ search

	/**
	 * One search result, cut down to what the list shows. The Repository's answer carries much more
	 * (the whole metadata, the original source record, file links); none of that reaches the browser.
	 *
	 * @param hasPreview whether {@code /preview} has an image for it
	 * @param blocked why it cannot be imported, in words for the user; null when it can
	 * @param blockedCode the same reason for programs, so that a UI can present "already here"
	 * differently from "cannot be used": {@link Blocked#ALREADY_IMPORTED}, {@code FILE_PENDING},
	 * {@code FILE_MISSING}, {@code UNSUPPORTED_TYPE}, {@code TOO_LARGE}, {@code NO_THUMBNAIL}
	 */
	public record SearchResult(String id, String title, String type, String creators, String license, String source,
			boolean readOnly, boolean hasPreview, String blocked, String blockedCode) {
	}

	/** Why an asset cannot be imported: a stable code and a sentence for the user. */
	record Blocked(String code, String message) {

		static final String ALREADY_IMPORTED = "ALREADY_IMPORTED";
	}

	public record SearchPage(List<SearchResult> items, String nextCursor) {
	}

	/**
	 * Searches the Repository for assets of one kind. The Repository matches the text against title
	 * and creator only.
	 */
	@GetMapping("/repository/assets")
	SearchPage search(@PathVariable UUID projectId, @RequestParam("q") String query,
			@RequestParam(name = "kind", defaultValue = AssetKinds.IMAGE) String kind,
			@RequestParam(name = "cursor", required = false) String cursor) {
		access.requireWritable(projectId);
		AssetKinds.Kind assetKind = kinds.require(kind);
		String text = query == null ? "" : query.trim();
		if (text.isEmpty() || text.length() > 200) {
			// No browsing of the whole Repository through this tool.
			throw ApiException.badRequest("INVALID_QUERY", "Type what to search for (at most 200 characters).");
		}
		Page page = repository.search(text, assetKind.repositoryType(), cursor);
		List<Asset> found = page == null || page.items() == null ? List.of() : page.items();
		Set<String> alreadyHere = assets.linkedAmong(projectId, found.stream().map(Asset::id).toList());
		List<SearchResult> items = new ArrayList<>();
		for (Asset asset : found) {
			Attribution attribution = RepositoryMetadata.attribution(asset);
			Blocked blocked = alreadyHere.contains(asset.id())
					? new Blocked(Blocked.ALREADY_IMPORTED, "Already in this project.") : blocked(asset, assetKind);
			items.add(new SearchResult(asset.id(), attribution.title(), RepositoryMetadata.type(asset),
					attribution.creators(), attribution.license(), asset.source(), asset.readOnly(),
					previewFile(asset) != null, blocked == null ? null : blocked.message(),
					blocked == null ? null : blocked.code()));
		}
		return new SearchPage(items, page == null ? null : page.nextCursor());
	}

	/**
	 * Why this asset cannot be imported as this kind, judged from what the Repository declares; null
	 * when it can. A file that is still being uploaded is told apart from one that is missing: the
	 * first is worth trying again later, the second is not.
	 */
	private Blocked blocked(Asset asset, AssetKinds.Kind kind) {
		FileInfo primary = asset.file(RepositoryClient.PRIMARY);
		if (primary == null) {
			FileInfo registered = asset.anyFile(RepositoryClient.PRIMARY);
			return registered != null && registered.pending()
					? new Blocked("FILE_PENDING", "Its file is still being uploaded to the UNICHE Repository. Try again later.")
					: new Blocked("FILE_MISSING", "It has no file at the UNICHE Repository.");
		}
		if (!kind.mediaTypes().contains(primary.mediaType())) {
			return new Blocked("UNSUPPORTED_TYPE",
					"Its file type (" + primary.mediaType() + ") is not one this tool accepts.");
		}
		if (primary.sizeBytes() != null && primary.sizeBytes() > kind.maxBytes()) {
			return new Blocked("TOO_LARGE", "Its file is larger than this tool accepts.");
		}
		if (kind.requiresThumbnail() && thumbnailFile(asset) == null) {
			return new Blocked("NO_THUMBNAIL", "It has no thumbnail image.");
		}
		return null;
	}

	/** The image that stands for the asset in a list: its thumbnail, else the work itself if that is an image. */
	private FileInfo previewFile(Asset asset) {
		FileInfo thumbnail = thumbnailFile(asset);
		if (thumbnail != null) {
			return thumbnail;
		}
		FileInfo primary = asset.file(RepositoryClient.PRIMARY);
		return primary != null && isAcceptedImage(primary) ? primary : null;
	}

	private FileInfo thumbnailFile(Asset asset) {
		FileInfo thumbnail = asset.file(RepositoryClient.THUMBNAIL);
		return thumbnail != null && isAcceptedImage(thumbnail) ? thumbnail : null;
	}

	private boolean isAcceptedImage(FileInfo file) {
		AssetKinds.Kind image = kinds.thumbnailKind();
		return image.mediaTypes().contains(file.mediaType())
				&& (file.sizeBytes() == null || file.sizeBytes() <= image.maxBytes());
	}

	/**
	 * The preview image of a Repository asset, for the search results. The bytes pass through this
	 * backend because the browser cannot send its token to the Repository in an {@code <img>}, and
	 * they are checked on the way like any image.
	 */
	@GetMapping("/repository/assets/{repositoryAssetId}/preview")
	ResponseEntity<byte[]> preview(@PathVariable UUID projectId, @PathVariable String repositoryAssetId) {
		access.requireWritable(projectId);
		FileInfo file = previewFile(repository.asset(repositoryAssetId));
		if (file == null) {
			throw ApiException.notFound("This asset has no preview image.");
		}
		AssetKinds.Kind image = kinds.thumbnailKind();
		byte[] bytes = repository.download(file.id(), image.maxBytes()).bytes();
		String contentType = kinds.validate(image, bytes);
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(contentType))
			.cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate())
			.body(bytes);
	}

	// ------------------------------------------------------------------ import

	public record ImportRequest(String repositoryAssetId) {
	}

	/**
	 * Copies a Repository asset into the project: downloads its file (and thumbnail), checks the
	 * bytes, stores them, and records where they came from.
	 */
	@PostMapping("/assets/import")
	@ResponseStatus(HttpStatus.CREATED)
	AssetView importAsset(@PathVariable UUID projectId, @RequestBody ImportRequest request) {
		access.requireWritable(projectId);
		assetController.requireRoom(projectId);
		if (request == null || request.repositoryAssetId() == null) {
			throw ApiException.badRequest("INVALID_REQUEST", "Say which asset to import.");
		}
		Asset asset = repository.asset(request.repositoryAssetId());
		if (!assets.linkedAmong(projectId, List.of(asset.id())).isEmpty()) {
			throw alreadyImported();
		}
		AssetKinds.Kind kind = kinds.forRepositoryType(RepositoryMetadata.type(asset))
			.orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "UNSUPPORTED_KIND",
					"This tool does not handle assets of this type."));
		Blocked blocked = blocked(asset, kind);
		if (blocked != null) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "NOT_IMPORTABLE",
					"This asset cannot be imported. " + blocked.message());
		}
		FileInfo primary = asset.file(RepositoryClient.PRIMARY);
		byte[] bytes = verified(primary, kind);
		String contentType = kinds.validate(kind, bytes);
		byte[] thumbnailBytes = null;
		String thumbnailType = null;
		if (kind.requiresThumbnail()) {
			thumbnailBytes = verified(thumbnailFile(asset), kinds.thumbnailKind());
			thumbnailType = kinds.validate(kinds.thumbnailKind(), thumbnailBytes);
		}
		Attribution attribution = RepositoryMetadata.attribution(asset);
		RepositoryLink link = new RepositoryLink(asset.id(), asset.currentVersionId(), primary.id(), Sha256.hex(bytes),
				RepositoryLink.IMPORTED, Instant.now(), currentUser.subject(), attribution);
		try {
			AssetRow row = assetController.store(projectId, UUID.randomUUID(), kind,
					RepositoryMetadata.filename(attribution.title(), contentType), bytes, contentType, thumbnailBytes,
					thumbnailType, link);
			return AssetView.of(row, currentUser.subject());
		}
		catch (DuplicateKeyException ex) {
			// Two imports of the same asset at once: the unique index let one through.
			throw alreadyImported();
		}
	}

	/**
	 * Downloads a file and proves it is the file the Repository described: same size, same
	 * checksum. Bytes that do not match are not an answer this tool can use.
	 */
	private byte[] verified(FileInfo file, AssetKinds.Kind kind) {
		Download download = repository.download(file.id(), kind.maxBytes());
		byte[] bytes = download.bytes();
		boolean sizeMatches = file.sizeBytes() == null || file.sizeBytes() == bytes.length;
		boolean checksumMatches = file.sha256() == null || file.sha256().equalsIgnoreCase(Sha256.hex(bytes));
		if (!sizeMatches || !checksumMatches) {
			throw RepositoryException.unavailable(null);
		}
		return bytes;
	}

	private static ApiException alreadyImported() {
		return ApiException.conflict("ALREADY_IMPORTED", "This asset is already in the project.");
	}

	// -------------------------------------------------------------------- info

	/**
	 * A linked asset as the Repository describes it now.
	 *
	 * @param available false when the Repository no longer has the asset, or no longer shows it to
	 * this user. The project's copy is not affected; the other fields are then null.
	 * @param metadata the Repository's metadata object, passed on as it is
	 * @param ownedByYou whether the Repository names the current user as the owner. Shown only;
	 * editing is not offered yet.
	 * @param newerVersion the Repository has moved on since the copy was taken. The copy is never
	 * refreshed behind the user's back.
	 */
	public record RepositoryInfo(boolean available, String assetId, String visibility, Boolean readOnly,
			String source, List<ExternalId> externalIds, Boolean ownedByYou, Boolean newerVersion, JsonNode metadata) {
	}

	@GetMapping("/assets/{assetId}/repository")
	RepositoryInfo info(@PathVariable UUID projectId, @PathVariable UUID assetId) {
		access.requireProject(projectId);
		AssetRow row = assetController.require(projectId, assetId);
		if (!row.linked()) {
			throw ApiException.notFound("This asset is not linked to the UNICHE Repository.");
		}
		Asset asset;
		try {
			asset = repository.asset(row.link().assetId());
		}
		catch (RepositoryException ex) {
			if (ex.isGone()) {
				return new RepositoryInfo(false, row.link().assetId(), null, null, null, null, null, null, null);
			}
			throw ex;
		}
		return new RepositoryInfo(true, asset.id(), asset.visibility(), asset.readOnly(), asset.source(),
				asset.externalIds() == null ? List.of() : asset.externalIds(),
				asset.ownerId() != null && asset.ownerId().equals(currentUser.subject()),
				asset.currentVersionId() != null && !asset.currentVersionId().equals(row.link().versionId()),
				asset.metadata());
	}

	// ------------------------------------------------------------------ export

	/**
	 * @param metadata the Repository's {@code AssetMetadata} object, as the export form filled it
	 * @param visibility {@code private} (the default) or {@code public}
	 * @param resume true to finish an unfinished export with the values it was started with; the
	 * other fields are then not needed
	 */
	public record ExportBody(JsonNode metadata, String visibility, Boolean resume) {
	}

	/**
	 * What an export ended with, as the Repository answered it.
	 *
	 * @param asset the project asset, now linked; its attribution is the Repository's answer
	 * @param visibility the visibility the Repository reports for the created asset
	 * @param resumed whether this finished an export started earlier (with the values of then)
	 */
	public record ExportResult(AssetView asset, String visibility, boolean resumed) {
	}

	/**
	 * Creates the asset at the Repository from the project's copy and records the link.
	 *
	 * <p>It cannot be undone from here: the tool never deletes at the Repository. That is why the
	 * idempotency key is saved <b>before</b> the first attempt, together with the request itself.
	 * Whatever fails afterwards, the next attempt repeats the same request with the same key, and
	 * the Repository answers with the asset it already made instead of making another.
	 *
	 * <p>The request is saved because the Repository answers a repeated key with what the first
	 * request made, whatever the repeat says. A retry with a changed title or visibility would
	 * otherwise "succeed" with the old values. So while an export is unfinished, a different request
	 * is refused ({@code EXPORT_PENDING}) and {@code resume} finishes the original.
	 */
	@PostMapping("/assets/{assetId}/export")
	ExportResult export(@PathVariable UUID projectId, @PathVariable UUID assetId, @RequestBody ExportBody body) {
		access.requireWritable(projectId);
		AssetRow row = assetController.require(projectId, assetId);
		if (row.linked()) {
			throw alreadyLinked();
		}
		AssetKinds.Kind kind = kinds.require(row.kind());

		ExportRequest request;
		UUID key = row.exportKey();
		boolean firstAttempt = false;
		if (body != null && Boolean.TRUE.equals(body.resume())) {
			if (key == null || row.exportRequest() == null) {
				throw ApiException.conflict("NOTHING_TO_RESUME", "There is no unfinished export of this asset to resume.");
			}
			request = row.exportRequest();
		}
		else {
			request = requested(body, kind);
			if (key == null) {
				UUID candidate = UUID.randomUUID();
				if (assets.startExport(projectId, assetId, candidate, request)) {
					key = candidate;
					firstAttempt = true;
				}
				else {
					// Another request started (or finished) an export of this asset meanwhile.
					row = assetController.require(projectId, assetId);
					if (row.linked()) {
						throw alreadyLinked();
					}
					key = row.exportKey();
				}
			}
			if (!firstAttempt) {
				if (row.exportRequest() == null) {
					// Started before requests were recorded: what it was started with is unknown.
					assets.recordLegacyExportRequest(projectId, assetId, key, request);
				}
				else if (!row.exportRequest().sameAs(request)) {
					throw ApiException.conflict("EXPORT_PENDING", "An earlier export of this asset did not finish, and it "
							+ "may already have created the asset at the UNICHE Repository. Resume it with the values it "
							+ "was started with; they cannot be changed now.");
				}
				else {
					request = row.exportRequest();
				}
			}
		}

		byte[] bytes = storage.load(row.storageKey()).orElseThrow(() -> ApiException.notFound("Asset not found."));
		Asset created;
		try {
			created = repository.upload(request.metadata(), request.visibility(),
					new Upload(bytes, row.contentType(), row.originalFilename()), key.toString());
		}
		catch (RepositoryException ex) {
			// A clear refusal of the very first attempt (invalid metadata, not allowed, too large)
			// means nothing was created: forget the key, so that the user can correct the values.
			// Anything else (no answer, a refusal of a repeat) may hide a created asset: keep it.
			if (firstAttempt && ex.status().is4xxClientError()) {
				assets.abandonExport(projectId, assetId, key);
			}
			throw ex;
		}

		// The thumbnail is a second file on the same version. On a retry it may be there already.
		if (row.thumbnail() != null && created.file(RepositoryClient.THUMBNAIL) == null) {
			byte[] thumbnail = storage.load(row.thumbnail().storageKey())
				.orElseThrow(() -> ApiException.notFound("Asset not found."));
			repository.addFile(created.id(), created.currentVersionId(), RepositoryClient.THUMBNAIL,
					new Upload(thumbnail, row.thumbnail().contentType(), "thumbnail"));
		}

		FileInfo primary = created.file(RepositoryClient.PRIMARY);
		assets.link(projectId, assetId,
				new RepositoryLink(created.id(), created.currentVersionId(), primary == null ? null : primary.id(),
						Sha256.hex(bytes), RepositoryLink.EXPORTED, Instant.now(), currentUser.subject(),
						RepositoryMetadata.attribution(created)));
		return new ExportResult(AssetView.of(assetController.require(projectId, assetId), currentUser.subject()),
				created.visibility(), !firstAttempt);
	}

	/** The request in the body, checked; visibility defaults to private. */
	private static ExportRequest requested(ExportBody body, AssetKinds.Kind kind) {
		JsonNode metadata = body == null ? null : body.metadata();
		RepositoryMetadata.requireExportable(metadata, kind);
		String visibility = body.visibility() == null ? "private" : body.visibility();
		if (!visibility.equals("private") && !visibility.equals("public")) {
			throw ApiException.badRequest("INVALID_VISIBILITY", "Visibility is private or public.");
		}
		return new ExportRequest(metadata, visibility, Instant.now());
	}

	private static ApiException alreadyLinked() {
		return ApiException.conflict("ALREADY_LINKED", "This asset is already linked to the UNICHE Repository.");
	}

}
