package eu.uniche.tool.authoring.platform.repository;

import java.util.List;

import tools.jackson.databind.JsonNode;

/**
 * The parts of the UNICHE Repository's API this tool reads. Field names follow the Repository's
 * JSON; fields the tool does not use (the bulky {@code rawSource} among them) are left out and
 * ignored when parsing.
 *
 * <p>Ids are kept as text. They are UUIDs today, but nothing here depends on that; the client checks
 * their shape before putting one into a URL.
 *
 * <p>Reference: https://ai-gateway.uniche-eccch.eu/docs?urls.primaryName=UNICHE+Repository
 */
public final class RepositoryModel {

	private RepositoryModel() {
	}

	/**
	 * An asset with its current version.
	 *
	 * @param ownerId who created it; null for imported records (and, today, for created ones too)
	 * @param readOnly the licence does not allow changes
	 * @param source {@code eccch}, {@code europeana}, {@code partner} or {@code local}
	 */
	public record Asset(String id, String ownerId, String visibility, boolean readOnly, String source,
			String currentVersionId, List<ExternalId> externalIds, Version currentVersion) {

		public List<FileInfo> files() {
			return currentVersion == null || currentVersion.files() == null ? List.of() : currentVersion.files();
		}

		/** The usable file with this role ({@code primary} or {@code thumbnail}), if there is one. */
		public FileInfo file(String role) {
			return files().stream().filter(f -> role.equals(f.role()) && f.available()).findFirst().orElse(null);
		}

		/**
		 * A file with this role whatever its status, if there is one. Only to explain why there is
		 * no usable one ({@link #file}): still {@code pending}, or missing altogether.
		 */
		public FileInfo anyFile(String role) {
			return files().stream().filter(f -> role.equals(f.role())).findFirst().orElse(null);
		}

		/** The metadata object, or an empty one; never null. */
		public JsonNode metadata() {
			return currentVersion == null || currentVersion.metadata() == null
					? tools.jackson.databind.node.JsonNodeFactory.instance.objectNode() : currentVersion.metadata();
		}
	}

	/** @param url the record's page at its source, when the Repository knows one */
	public record ExternalId(String provider, String identifier, String url) {
	}

	/**
	 * One saved state of an asset's metadata.
	 *
	 * @param metadata kept as a JSON tree: the tool passes it to its UI and back without modelling
	 * every field, so a field the Repository adds later does not get lost on the way
	 */
	public record Version(String id, String assetId, JsonNode metadata, List<FileInfo> files) {
	}

	/** @param role {@code primary} (the work itself) or {@code thumbnail} (a small preview image) */
	public record FileInfo(String id, String role, String status, String mediaType, String sha256, Long sizeBytes) {

		public boolean available() {
			return "available".equals(status);
		}

		/** Registered, but its bytes have not arrived or have not been checked yet. */
		public boolean pending() {
			return "pending".equals(status);
		}
	}

	/** {@code GET /assets}. {@code nextCursor} is null on the last page. */
	public record Page(List<Asset> items, String nextCursor) {
	}

	/** The answer of {@code POST /assets/{id}/versions/{versionId}/files}. */
	record FileRegistration(FileInfo file, String uploadId) {
	}

	/** The body of {@code POST /assets/{id}/versions/{versionId}/files}. */
	record RegisterFile(String mediaType, String role, String sha256, long sizeBytes) {
	}

	/** Bytes of a file with the media type the Repository declared for them. */
	public record Download(byte[] bytes, String mediaType) {
	}

	/** A file to send: the bytes, their media type and a name for the multipart part. */
	public record Upload(byte[] bytes, String mediaType, String filename) {
	}

	/**
	 * The two error bodies the Repository answers with: its own ({@code title}, {@code detail},
	 * {@code code}) and the gateway's request decoder's ({@code error_message}).
	 */
	record Problem(String title, String detail, String code,
			@com.fasterxml.jackson.annotation.JsonProperty("error_message") String errorMessage) {

		String message() {
			if (detail != null && !detail.isBlank()) {
				return detail;
			}
			return title != null && !title.isBlank() ? title : errorMessage;
		}
	}

}
