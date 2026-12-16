package eu.uniche.tool.authoring.asset;

import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;

import eu.uniche.tool.authoring.asset.AssetRow.Attribution;
import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Asset;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.ExternalId;

/**
 * Reads the few things the tool itself needs out of a Repository asset's metadata. The metadata is
 * otherwise passed between the Repository and the UI as it is; only what ends up in the tool's
 * database (the attribution) or decides something (the type) is picked out here.
 *
 * <p>Shape of the metadata: {@code identity} (type, title[], description[], subjects[],
 * keywords[], creators[]), {@code place}, {@code time}, {@code rights} (copyrightStatement, license).
 */
final class RepositoryMetadata {

	private RepositoryMetadata() {
	}

	/** The asset type ({@code image}, {@code 3d}, …), or an empty text when it is missing. */
	static String type(Asset asset) {
		return asset.metadata().path("identity").path("type").asString("");
	}

	/** What is shown next to a copy of this asset. */
	static Attribution attribution(Asset asset) {
		JsonNode metadata = asset.metadata();
		String url = null;
		if (asset.externalIds() != null) {
			url = asset.externalIds().stream().map(ExternalId::url).filter(RepositoryMetadata::isWebLink).findFirst().orElse(null);
		}
		String license = metadata.path("rights").path("license").asString(null);
		return new Attribution(asset.source(), title(metadata), creators(metadata), isWebLink(license) ? license : null, url);
	}

	/**
	 * A title is a list, one entry per language. Where one line is needed, English wins, otherwise
	 * the first entry.
	 */
	static String title(JsonNode metadata) {
		String first = null;
		for (JsonNode entry : metadata.path("identity").path("title")) {
			String value = entry.path("value").asString("").trim();
			if (value.isEmpty()) {
				continue;
			}
			if ("en".equals(entry.path("lang").asString(""))) {
				return value;
			}
			if (first == null) {
				first = value;
			}
		}
		return first == null ? "Untitled" : first;
	}

	private static String creators(JsonNode metadata) {
		List<String> names = new ArrayList<>();
		for (JsonNode creator : metadata.path("identity").path("creators")) {
			String name = creator.path("name").asString("").trim();
			if (!name.isEmpty()) {
				names.add(name);
			}
		}
		return names.isEmpty() ? null : String.join("; ", names);
	}

	/** Links are stored to be shown as links, so only http(s) ones are kept. */
	private static boolean isWebLink(String value) {
		return value != null && (value.startsWith("https://") || value.startsWith("http://"));
	}

	/** A display name for an imported file: the title, made harmless, with an ending for its type. */
	static String filename(String title, String contentType) {
		String name = title.replaceAll("[\\p{Cntrl}/\\\\]", " ").trim();
		if (name.length() > 150) {
			name = name.substring(0, 150).trim();
		}
		String ending = switch (contentType) {
			case "image/png" -> ".png";
			case "image/jpeg" -> ".jpg";
			case "image/webp" -> ".webp";
			case "model/gltf-binary" -> ".glb";
			default -> "";
		};
		return (name.isEmpty() ? "asset" : name) + ending;
	}

	/**
	 * The least the tool checks before sending metadata to the Repository: it is an object, its type
	 * is the asset's own kind, and it has a title. Everything else is the Repository's to judge; its
	 * refusal comes back to the user with the Repository's own words.
	 */
	static void requireExportable(JsonNode metadata, AssetKinds.Kind kind) {
		if (metadata == null || !metadata.isObject()) {
			throw ApiException.badRequest("INVALID_METADATA", "The metadata is missing.");
		}
		if (!kind.repositoryType().equals(metadata.path("identity").path("type").asString(""))) {
			throw ApiException.badRequest("INVALID_METADATA", "The type must be " + kind.repositoryType() + " for this asset.");
		}
		boolean titled = false;
		for (JsonNode entry : metadata.path("identity").path("title")) {
			titled |= !entry.path("value").asString("").isBlank();
		}
		if (!titled) {
			throw ApiException.badRequest("INVALID_METADATA", "Give the asset a title.");
		}
	}

}
