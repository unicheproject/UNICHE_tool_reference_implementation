package eu.uniche.tool.authoring.storage;

import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import eu.uniche.tool.authoring.AppProperties;
import eu.uniche.tool.authoring.common.ApiException;

/**
 * Decides whether uploaded bytes are an image this tool accepts, and of which type.
 *
 * <p>The type is read from the first bytes of the file, not from the {@code Content-Type} the
 * browser sent or from the file name: both are chosen by the uploader. PNG, JPEG and WebP are
 * accepted, the same set the Catalogue accepts for branding images. SVG is left out on purpose: it
 * can carry scripts.
 */
@Component
public class ImageValidator {

	private final long maxBytes;

	ImageValidator(AppProperties properties) {
		this.maxBytes = properties.assets().maxBytes();
	}

	/** @return the content type detected from the bytes; throws when the upload is not acceptable */
	public String requireImage(byte[] bytes) {
		if (bytes == null || bytes.length == 0) {
			throw ApiException.badRequest("EMPTY_FILE", "The file is empty.");
		}
		if (bytes.length > maxBytes) {
			throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE",
					"The image is larger than the limit of " + (maxBytes / (1024 * 1024)) + " MB.");
		}
		String type = detect(bytes);
		if (type == null || !type.startsWith("image/")) {
			throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_IMAGE",
					"Only PNG, JPEG and WebP images are accepted.");
		}
		return type;
	}

	/**
	 * The media type the first bytes say this is, or null when it is nothing this tool knows. Besides
	 * the three image types it recognises a binary glTF 3D model, which {@code asset.AssetKinds}
	 * accepts for the 3D kind.
	 */
	public static String detect(byte[] b) {
		if (startsWith(b, 0, "glTF".getBytes(StandardCharsets.US_ASCII))) {
			return "model/gltf-binary";
		}
		if (startsWith(b, 0, new byte[] { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A })) {
			return "image/png";
		}
		if (startsWith(b, 0, new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF })) {
			return "image/jpeg";
		}
		if (startsWith(b, 0, "RIFF".getBytes(StandardCharsets.US_ASCII))
				&& startsWith(b, 8, "WEBP".getBytes(StandardCharsets.US_ASCII))) {
			return "image/webp";
		}
		return null;
	}

	private static boolean startsWith(byte[] data, int offset, byte[] signature) {
		if (data.length < offset + signature.length) {
			return false;
		}
		for (int i = 0; i < signature.length; i++) {
			if (data[offset + i] != signature[i]) {
				return false;
			}
		}
		return true;
	}

}
