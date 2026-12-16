package eu.uniche.tool.authoring.platform.repository;

import tools.jackson.databind.JsonNode;

import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Asset;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Download;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Page;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Upload;

/**
 * Everything this tool asks of the UNICHE Repository, the platform's storage for assets.
 *
 * <p>The contract, whatever the implementation:
 * <ul>
 * <li>Every call is made <b>as the current user</b>: their own token is forwarded unchanged. What
 * they may see or change is the Repository's decision.</li>
 * <li>An answer the Repository clearly gave ({@code 400}, {@code 403}, {@code 404}, {@code 409})
 * is reported as a {@link RepositoryException} with that status.</li>
 * <li>Anything else (timeout, {@code 5xx}, an unreadable body) is "unavailable" ({@code 503}).</li>
 * <li>URLs are built from the configured base and an id. A link found in a response is never
 * followed: a response must not be able to point this backend at another host.</li>
 * </ul>
 *
 * <p>The tool never deletes at the Repository, so there is no method for it. Editing an asset's
 * metadata (a new version) is not here yet either: it waits for the Repository's ownership rules.
 */
public interface RepositoryClient {

	String PRIMARY = "primary";

	String THUMBNAIL = "thumbnail";

	/**
	 * Assets whose title or creator contains the text, of one type.
	 *
	 * @param type a Repository asset type ({@code image}, {@code 3d}, …)
	 * @param cursor the {@code nextCursor} of the previous page, or null for the first
	 */
	Page search(String query, String type, String cursor);

	Asset asset(String assetId);

	/**
	 * The bytes of a file. Reading stops at {@code maxBytes}: a larger file is refused, whatever
	 * size the Repository declared for it.
	 */
	Download download(String fileId, long maxBytes);

	/**
	 * Creates an asset with its primary file. Calling it again with the same key returns the asset
	 * the first call created, so a retry after a failure never makes a second one.
	 *
	 * @param metadata the Repository's {@code AssetMetadata} object
	 * @param visibility {@code private} or {@code public}
	 */
	Asset upload(JsonNode metadata, String visibility, Upload file, String idempotencyKey);

	/** Adds a file (the thumbnail) to a version of an asset. */
	void addFile(String assetId, String versionId, String role, Upload file);

}
