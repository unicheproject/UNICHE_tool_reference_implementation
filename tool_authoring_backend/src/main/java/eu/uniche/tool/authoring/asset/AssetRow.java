package eu.uniche.tool.authoring.asset;

import java.time.Instant;
import java.util.UUID;

/**
 * Metadata of one uploaded image. The bytes are in the file storage under {@code storageKey}.
 *
 * @param originalFilename the uploader's file name, for display only
 * @param contentType detected from the bytes at upload
 * @param createdBy subject of the user who uploaded it
 */
public record AssetRow(UUID id, UUID projectId, String storageKey, String originalFilename, String contentType,
		long sizeBytes, String createdBy, Instant createdAt) {
}
