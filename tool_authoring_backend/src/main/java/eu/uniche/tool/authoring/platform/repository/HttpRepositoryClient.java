package eu.uniche.tool.authoring.platform.repository;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.JsonNode;

import eu.uniche.tool.authoring.AppProperties;
import eu.uniche.tool.authoring.common.ApiException;
import eu.uniche.tool.authoring.common.Sha256;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Asset;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Download;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.FileRegistration;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Page;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Problem;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.RegisterFile;
import eu.uniche.tool.authoring.platform.repository.RepositoryModel.Upload;
import eu.uniche.tool.authoring.platform.security.CurrentUser;

/**
 * {@link RepositoryClient} over HTTP. The same three things as in the Catalogue client happen here
 * and nowhere else: the user's token is attached, time limits are set, and the Repository's HTTP
 * answers become {@link RepositoryException}.
 */
@Component
class HttpRepositoryClient implements RepositoryClient {

	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

	// Questions and answers in JSON: a slow Repository must not hold request threads for long.
	private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

	// Moving a file takes as long as the file is big.
	private static final Duration TRANSFER_TIMEOUT = Duration.ofSeconds(120);

	// What an id may look like before it goes into a URL. Ids come from the Repository's own
	// answers and from the tool's database, but a path is built from them, so they are checked.
	private static final Pattern ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

	private final RestClient http;

	private final RestClient transfers;

	private final CurrentUser currentUser;

	HttpRepositoryClient(RestClient.Builder builder, AppProperties properties, CurrentUser currentUser) {
		String baseUrl = properties.repository().baseUrl();
		this.http = builder.clone().baseUrl(baseUrl).requestFactory(requests(READ_TIMEOUT)).build();
		this.transfers = builder.clone().baseUrl(baseUrl).requestFactory(requests(TRANSFER_TIMEOUT)).build();
		this.currentUser = currentUser;
	}

	private static JdkClientHttpRequestFactory requests(Duration readTimeout) {
		JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
		requests.setReadTimeout(readTimeout);
		return requests;
	}

	@Override
	public Page search(String query, String type, String cursor) {
		return call(() -> http.get().uri(uri -> {
			uri.path("/assets").queryParam("q", "{q}").queryParam("type", "{type}");
			if (cursor != null && !cursor.isBlank()) {
				return uri.queryParam("cursor", "{cursor}").build(query, type, cursor);
			}
			return uri.build(query, type);
		}).headers(this::asUser).retrieve().body(Page.class));
	}

	@Override
	public Asset asset(String assetId) {
		return call(() -> http.get().uri("/assets/{id}", id(assetId)).headers(this::asUser).retrieve().body(Asset.class));
	}

	@Override
	public Download download(String fileId, long maxBytes) {
		return call(() -> transfers.get().uri("/files/{id}", id(fileId)).headers(this::asUser).exchange((request, response) -> {
			if (!response.getStatusCode().is2xxSuccessful()) {
				// No error decoding here: the status is all that matters for a file.
				throw translate(response.getStatusCode().value(), null);
			}
			MediaType type = response.getHeaders().getContentType();
			return new Download(readAtMost(response.getBody(), maxBytes), type == null ? null : type.toString());
		}));
	}

	/** Reads the stream to its end, refusing it as soon as it turns out longer than the limit. */
	private static byte[] readAtMost(InputStream body, long maxBytes) throws IOException {
		int limit = (int) Math.min(maxBytes, Integer.MAX_VALUE - 16);
		byte[] bytes = body.readNBytes(limit + 1);
		if (bytes.length > limit) {
			throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE",
					"The file at the UNICHE Repository is larger than this tool accepts.");
		}
		return bytes;
	}

	@Override
	public Asset upload(JsonNode metadata, String visibility, Upload file, String idempotencyKey) {
		// One multipart request: the metadata as a JSON part, the file as a part whose Content-Type
		// tells the Repository what it is. The checksum lets the Repository verify what arrived.
		MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
		HttpHeaders json = new HttpHeaders();
		json.setContentType(MediaType.APPLICATION_JSON);
		form.add("metadata", new HttpEntity<>(metadata.toString(), json));
		form.add("visibility", visibility);
		form.add("sha256", Sha256.hex(file.bytes()));
		form.add("file", filePart(file));
		return call(() -> transfers.post()
			.uri("/assets:upload")
			.headers(this::asUser)
			.header("Idempotency-Key", idempotencyKey)
			.contentType(MediaType.MULTIPART_FORM_DATA)
			.body(form)
			.retrieve()
			.body(Asset.class));
	}

	@Override
	public void addFile(String assetId, String versionId, String role, Upload file) {
		// Step 1: say what is coming. Step 2: send the bytes to the upload the Repository opened.
		FileRegistration registration = call(() -> http.post()
			.uri("/assets/{id}/versions/{version}/files", id(assetId), id(versionId))
			.headers(this::asUser)
			.contentType(MediaType.APPLICATION_JSON)
			.body(new RegisterFile(file.mediaType(), role, Sha256.hex(file.bytes()), file.bytes().length))
			.retrieve()
			.body(FileRegistration.class));
		if (registration == null || registration.uploadId() == null) {
			throw RepositoryException.unavailable(null);
		}
		// The answer also carries an uploadUrl. It is not used: the URL is built here from the id.
		call(() -> transfers.put()
			.uri("/uploads/{id}", id(registration.uploadId()))
			.headers(this::asUser)
			.contentType(MediaType.APPLICATION_OCTET_STREAM)
			.body(file.bytes())
			.retrieve()
			.toBodilessEntity());
	}

	private static HttpEntity<ByteArrayResource> filePart(Upload file) {
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.parseMediaType(file.mediaType()));
		return new HttpEntity<>(new ByteArrayResource(file.bytes()) {
			@Override
			public String getFilename() {
				return file.filename();
			}
		}, headers);
	}

	private static String id(String value) {
		if (value == null || !ID.matcher(value).matches()) {
			throw new RepositoryException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found.");
		}
		return value;
	}

	/** Forwards the token of the user who made the current request, unchanged. */
	private void asUser(HttpHeaders headers) {
		headers.setBearerAuth(currentUser.rawToken());
	}

	/** Runs one call and translates every way it can fail. */
	private <T> T call(Supplier<T> request) {
		try {
			return request.get();
		}
		catch (ApiException ex) {
			throw ex;
		}
		catch (RestClientResponseException ex) {
			throw translate(ex.getStatusCode().value(), problem(ex));
		}
		catch (ResourceAccessException ex) {
			// Timeout, refused connection, DNS failure: the Repository could not be asked.
			throw RepositoryException.unavailable(ex);
		}
		catch (RestClientException ex) {
			// An answer that could not be read as what was expected.
			throw RepositoryException.unavailable(ex);
		}
	}

	private static RepositoryException translate(int status, Problem problem) {
		String message = problem == null ? null : problem.message();
		return switch (status) {
			case 400 -> new RepositoryException(HttpStatus.BAD_REQUEST, "REPOSITORY_REJECTED",
					message != null ? "The UNICHE Repository rejected the request: " + message
							: "The UNICHE Repository rejected the request.");
			case 403 -> new RepositoryException(HttpStatus.FORBIDDEN, "FORBIDDEN",
					message != null ? "The UNICHE Repository refused: " + message : "You are not allowed to do this.");
			case 404 -> new RepositoryException(HttpStatus.NOT_FOUND, "NOT_FOUND",
					"Not found at the UNICHE Repository.");
			// 409 says why in `code` (read_only, duplicate_asset, …); 412 is "changed meanwhile".
			case 409 -> new RepositoryException(HttpStatus.CONFLICT,
					problem != null && problem.code() != null ? "REPOSITORY_" + problem.code().toUpperCase()
							: "REPOSITORY_CONFLICT",
					message != null ? message : "The UNICHE Repository refused the change.");
			case 412 -> new RepositoryException(HttpStatus.CONFLICT, "REPOSITORY_CHANGED",
					"The asset was changed at the UNICHE Repository meanwhile. Reload and try again.");
			case 413 -> new RepositoryException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE",
					"The file is larger than the UNICHE Repository accepts.");
			// This backend accepted the token a moment ago, so the Repository refusing it is not the
			// same as "signed out" here: it may have expired on the way, or the platform may disagree
			// about it. It is kept apart from "unavailable" so that the UI does not suggest retrying,
			// and it is not a 401 of this API, which would send the browser to the IdP at once.
			case 401 -> RepositoryException.authRejected();
			// 5xx or anything unexpected is never read as an answer.
			default -> RepositoryException.unavailable(null);
		};
	}

	private static Problem problem(RestClientResponseException ex) {
		try {
			return ex.getResponseBodyAs(Problem.class);
		}
		catch (RuntimeException unreadable) {
			return null;
		}
	}

}
