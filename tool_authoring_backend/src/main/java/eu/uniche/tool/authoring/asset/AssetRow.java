package eu.uniche.tool.authoring.asset;

import java.time.Instant;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

/**
 * Metadata of one asset of a project. The bytes are in the file storage under {@code storageKey}.
 *
 * @param kind which {@link AssetKinds.Kind} this is
 * @param originalFilename the uploader's file name (or one made from the Repository title), for
 * display only
 * @param contentType detected from the bytes when they arrived
 * @param createdBy subject of the user who uploaded or imported it
 * @param thumbnail the preview image of a kind that needs one, otherwise null
 * @param link where the asset came from or went to at the UNICHE Repository; null for an asset
 * that was uploaded from a computer and never exported
 * @param exportKey the idempotency key of an export that was started; kept so that a retry resumes
 * it instead of creating a second asset at the Repository
 * @param exportRequest what that export was started with, saved with the key: a retry sends exactly
 * this again. Null when no export was started (or for one started before it was recorded).
 */
public record AssetRow(UUID id, UUID projectId, String kind, String storageKey, String originalFilename,
		String contentType, long sizeBytes, String createdBy, Instant createdAt, Thumbnail thumbnail,
		RepositoryLink link, UUID exportKey, ExportRequest exportRequest) {

	/**
	 * The request of an export, as the user submitted it.
	 *
	 * @param metadata the Repository's {@code AssetMetadata} object
	 * @param visibility {@code private} or {@code public}
	 */
	public record ExportRequest(JsonNode metadata, String visibility, Instant startedAt) {

		/** Same metadata and visibility: the same request, which may reuse the same key. */
		public boolean sameAs(ExportRequest other) {
			return other != null && metadata.equals(other.metadata) && visibility.equals(other.visibility);
		}
	}

	/** An export was started and has not finished: the next attempt must resume it. */
	public boolean exportUnfinished() {
		return link == null && exportKey != null;
	}

	public record Thumbnail(String storageKey, String contentType, long sizeBytes) {
	}

	/**
	 * The provenance of a linked asset. The first group identifies it: enough to find the asset
	 * again, to tell whether the Repository has moved on, and to prove the copy is unaltered.
	 *
	 * @param assetId the Repository asset. The id that must never be lost.
	 * @param versionId the version that was current when the copy was taken or the export made
	 * @param fileId the Repository file whose bytes this row holds
	 * @param sha256 checksum of those bytes, as verified on import or sent on export
	 * @param direction {@link #IMPORTED} or {@link #EXPORTED}
	 * @param linkedBy subject of the user who imported or exported. For display and tracing; it is
	 * not a permission: who may edit the Repository asset is the Repository's decision.
	 */
	public record RepositoryLink(String assetId, String versionId, String fileId, String sha256, String direction,
			Instant linkedAt, String linkedBy, Attribution attribution) {

		public static final String IMPORTED = "imported";

		public static final String EXPORTED = "exported";
	}

	/**
	 * A copy of what has to be shown next to the asset wherever it is shown. It is a copy on
	 * purpose: the public view shows it without calling anything, and it is still there if the
	 * asset is later removed from the Repository.
	 *
	 * @param source where the asset originally comes from: eccch, europeana, partner or local
	 * @param title one title (English if there is one)
	 * @param creators the creators' names, joined
	 * @param license the licence or rights statement, as a link
	 * @param url the record's page at its source, when the Repository knows one
	 */
	public record Attribution(String source, String title, String creators, String license, String url) {
	}

	public boolean linked() {
		return link != null;
	}

}
