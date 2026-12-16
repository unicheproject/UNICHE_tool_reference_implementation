package eu.uniche.tool.authoring;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Every setting of the tool, bound from {@code app.*} in application.yaml, which takes the values
 * from the environment. The required ones have no default there: the application refuses to start
 * rather than run against the wrong Catalogue or under the wrong tool slug.
 *
 * @param catalogue where the UNICHE Catalogue is
 * @param repository where the UNICHE Repository is
 * @param tool this tool's identity on the platform
 * @param storage where uploaded bytes are kept
 * @param assets limits on what authors may upload
 */
@ConfigurationProperties("app")
public record AppProperties(Catalogue catalogue, Repository repository, Tool tool, Storage storage, Assets assets) {

	/** @param baseUrl Catalogue base URL without {@code /api/v1} and without a trailing slash */
	public record Catalogue(String baseUrl) {
	}

	/** @param baseUrl base URL of the Repository API, without a trailing slash */
	public record Repository(String baseUrl) {
	}

	/**
	 * @param slug this tool's slug in the Catalogue's tool registry; projects are created for it and
	 * the project lists are filtered by it
	 */
	public record Tool(String slug) {
	}

	/** @param dir directory of the filesystem storage; a volume in every deployment */
	public record Storage(Path dir) {
	}

	/**
	 * @param maxBytes largest accepted image, in bytes
	 * @param max3dBytes largest accepted 3D model, in bytes
	 * @param maxPerProject how many assets one project may hold
	 */
	public record Assets(long maxBytes, long max3dBytes, int maxPerProject) {
	}

}
