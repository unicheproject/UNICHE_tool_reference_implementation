package eu.uniche.tool.authoring.project;

import java.time.Instant;
import java.util.UUID;

/**
 * The tool's companion row of a Catalogue project.
 *
 * @param id the Catalogue's project UUID; the one project id used everywhere
 * @param orgId copy of the Catalogue value
 * @param name copy of the Catalogue value, refreshed on every access
 * @param slug copy of the Catalogue value
 * @param status copy of the Catalogue value
 * @param description tool field: long plain text
 * @param published tool field: whether the anonymous experience app shows the project
 * @param publicOrgName public snapshot: organisation name shown to the audience
 * @param publicImageKey public snapshot: storage key of the image copy, or null
 * @param publicImageContentType public snapshot: type of that image
 * @param publicSyncedAt when the snapshot was last copied from the Catalogue
 */
public record ProjectRow(UUID id, UUID orgId, String name, String slug, String status, String description,
		boolean published, String publicOrgName, String publicImageKey, String publicImageContentType,
		Instant publicSyncedAt) {
}
