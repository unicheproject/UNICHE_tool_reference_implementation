package eu.uniche.tool.authoring.asset;

import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import eu.uniche.tool.authoring.AppProperties;
import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.storage.ImageValidator;

/**
 * The kinds of asset this tool handles, in one table. Upload, search at the UNICHE Repository,
 * import and export all read it, and the frontend gets it from {@code GET /asset-kinds}, so the
 * rules cannot drift apart.
 *
 * <p><b>To teach the tool another kind</b> (video, say): add a row here and a signature to
 * {@link ImageValidator#detect}. Nothing else changes.
 */
@Component
public class AssetKinds {

	/**
	 * @param name the kind as the tool stores it in {@code project_asset.kind}
	 * @param label for people
	 * @param repositoryType the asset type the UNICHE Repository uses for this kind
	 * @param mediaTypes what a file of this kind may be, as detected from its bytes
	 * @param extensions file name endings, for the browser's file chooser only
	 * @param maxBytes largest accepted file
	 * @param requiresThumbnail the file cannot be shown as it is, so a preview image must come with
	 * it. The tool does not generate one: the user supplies it, or the Repository has it.
	 */
	public record Kind(String name, String label, String repositoryType, List<String> mediaTypes,
			List<String> extensions, long maxBytes, boolean requiresThumbnail) {
	}

	public static final String IMAGE = "image";

	private static final List<String> IMAGE_TYPES = List.of("image/png", "image/jpeg", "image/webp");

	private final List<Kind> kinds;

	AssetKinds(AppProperties properties) {
		this.kinds = List.of(
				new Kind(IMAGE, "Image", "image", IMAGE_TYPES, List.of(".png", ".jpg", ".jpeg", ".webp"),
						properties.assets().maxBytes(), false),
				new Kind("3d", "3D model", "3d", List.of("model/gltf-binary"), List.of(".glb"),
						properties.assets().max3dBytes(), true));
	}

	public List<Kind> all() {
		return kinds;
	}

	/** The kind with this name; an unknown name is the caller's mistake. */
	public Kind require(String name) {
		return kinds.stream()
			.filter(kind -> kind.name().equals(name))
			.findFirst()
			.orElseThrow(() -> ApiException.badRequest("UNKNOWN_KIND", "This tool does not handle assets of that kind."));
	}

	/** The kind that stands for a Repository asset type, if the tool handles that type. */
	public Optional<Kind> forRepositoryType(String repositoryType) {
		return kinds.stream().filter(kind -> kind.repositoryType().equals(repositoryType)).findFirst();
	}

	/** The thumbnail of any kind is an image, under the image kind's rules. */
	public Kind thumbnailKind() {
		return require(IMAGE);
	}

	/**
	 * Decides whether these bytes are an acceptable file of the kind.
	 *
	 * <p>The type is read from the first bytes, never from a declared {@code Content-Type} or a file
	 * name: whoever sends the file chooses both. This holds for a file from the Repository as much
	 * as for one from a browser.
	 *
	 * @return the media type detected from the bytes
	 */
	public String validate(Kind kind, byte[] bytes) {
		if (bytes == null || bytes.length == 0) {
			throw ApiException.badRequest("EMPTY_FILE", "The file is empty.");
		}
		if (bytes.length > kind.maxBytes()) {
			throw tooLarge(kind);
		}
		String type = ImageValidator.detect(bytes);
		if (type == null || !kind.mediaTypes().contains(type)) {
			throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
					IMAGE.equals(kind.name()) ? "UNSUPPORTED_IMAGE" : "UNSUPPORTED_FILE",
					IMAGE.equals(kind.name()) ? "Only PNG, JPEG and WebP images are accepted."
							: "This is not a file the tool accepts as " + kind.label() + " ("
									+ String.join(", ", kind.extensions()) + ").");
		}
		return type;
	}

	public static ApiException tooLarge(Kind kind) {
		return new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE",
				"The file is larger than the limit of " + (kind.maxBytes() / (1024 * 1024)) + " MB for " + kind.label() + ".");
	}

}
