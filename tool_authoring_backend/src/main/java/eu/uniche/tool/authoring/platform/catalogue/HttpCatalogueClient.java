package eu.uniche.tool.authoring.platform.catalogue;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import eu.uniche.tool.authoring.AppProperties;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.Authorization;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.CreateProject;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.Image;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.Organisation;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.Project;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.RenameProject;
import eu.uniche.tool.authoring.platform.security.CurrentUser;

/**
 * {@link CatalogueClient} over HTTP. Three things happen here and nowhere else: the user's token is
 * attached, time limits are set, and the Catalogue's HTTP answers become {@link CatalogueException}.
 */
@Component
class HttpCatalogueClient implements CatalogueClient {

	// A slow Catalogue must not hold request threads of this backend for long.
	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

	private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

	private static final ParameterizedTypeReference<List<Organisation>> ORGANISATIONS = new ParameterizedTypeReference<>() {
	};

	private static final ParameterizedTypeReference<List<Project>> PROJECTS = new ParameterizedTypeReference<>() {
	};

	private final RestClient http;

	private final CurrentUser currentUser;

	HttpCatalogueClient(RestClient.Builder builder, AppProperties properties, CurrentUser currentUser) {
		JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
		requests.setReadTimeout(READ_TIMEOUT);
		this.http = builder.baseUrl(properties.catalogue().baseUrl() + "/api/v1").requestFactory(requests).build();
		this.currentUser = currentUser;
	}

	@Override
	public Authorization authorization() {
		return call(() -> http.get().uri("/me/authorization").headers(this::asUser).retrieve().body(Authorization.class));
	}

	@Override
	public List<Organisation> organisations() {
		return call(() -> http.get().uri("/organisations").headers(this::asUser).retrieve().body(ORGANISATIONS));
	}

	@Override
	public Organisation organisation(UUID orgId) {
		return call(() -> http.get()
			.uri("/organisations/{id}", orgId)
			.headers(this::asUser)
			.retrieve()
			.body(Organisation.class));
	}

	@Override
	public Optional<Image> organisationImage(UUID orgId) {
		return image("/organisations/{id}/image", orgId);
	}

	@Override
	public List<Project> projects(UUID orgId) {
		return call(() -> http.get()
			.uri("/organisations/{id}/projects", orgId)
			.headers(this::asUser)
			.retrieve()
			.body(PROJECTS));
	}

	@Override
	public Project project(UUID projectId) {
		return call(
				() -> http.get().uri("/projects/{id}", projectId).headers(this::asUser).retrieve().body(Project.class));
	}

	@Override
	public Project createProject(UUID orgId, String name, String slug, String toolSlug) {
		return call(() -> http.post()
			.uri("/organisations/{id}/projects", orgId)
			.headers(this::asUser)
			.contentType(MediaType.APPLICATION_JSON)
			.body(new CreateProject(name, slug, toolSlug))
			.retrieve()
			.body(Project.class));
	}

	@Override
	public Project renameProject(UUID projectId, String name) {
		return call(() -> http.put()
			.uri("/projects/{id}", projectId)
			.headers(this::asUser)
			.contentType(MediaType.APPLICATION_JSON)
			.body(new RenameProject(name))
			.retrieve()
			.body(Project.class));
	}

	@Override
	public Optional<Image> projectImage(UUID projectId) {
		return image("/projects/{id}/image", projectId);
	}

	@Override
	public Project setProjectImage(UUID projectId, String filename, String contentType, byte[] bytes) {
		// The Catalogue expects a multipart form with one part named "file".
		HttpHeaders partHeaders = new HttpHeaders();
		partHeaders.setContentType(MediaType.parseMediaType(contentType));
		MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
		form.add("file", new org.springframework.http.HttpEntity<>(new ByteArrayResource(bytes) {
			@Override
			public String getFilename() {
				return filename;
			}
		}, partHeaders));
		return call(() -> http.post()
			.uri("/projects/{id}/image", projectId)
			.headers(this::asUser)
			.contentType(MediaType.MULTIPART_FORM_DATA)
			.body(form)
			.retrieve()
			.body(Project.class));
	}

	@Override
	public void removeProjectImage(UUID projectId) {
		call(() -> http.delete().uri("/projects/{id}/image", projectId).headers(this::asUser).retrieve().toBodilessEntity());
	}

	/** An image endpoint answers 404 both for "no image" and "no access"; either way there is none to show. */
	private Optional<Image> image(String path, UUID id) {
		try {
			ResponseEntity<byte[]> response = call(
					() -> http.get().uri(path, id).headers(this::asUser).retrieve().toEntity(byte[].class));
			MediaType type = response.getHeaders().getContentType();
			if (response.getBody() == null || type == null) {
				return Optional.empty();
			}
			return Optional.of(new Image(response.getBody(), type.toString()));
		}
		catch (CatalogueException ex) {
			if (ex.isNotFound()) {
				return Optional.empty();
			}
			throw ex;
		}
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
		catch (RestClientResponseException ex) {
			throw translate(ex);
		}
		catch (ResourceAccessException ex) {
			// Timeout, refused connection, DNS failure: the Catalogue could not be asked.
			throw CatalogueException.unavailable(ex);
		}
	}

	private static CatalogueException translate(RestClientResponseException ex) {
		HttpStatusCode status = ex.getStatusCode();
		String message = catalogueMessage(ex);
		return switch (status.value()) {
			case 401 -> new CatalogueException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
					"The UNICHE Catalogue did not accept the sign-in. Please sign in again.");
			case 403 -> new CatalogueException(HttpStatus.FORBIDDEN, "FORBIDDEN",
					message != null ? message : "You are not allowed to do this.");
			case 404 -> new CatalogueException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found.");
			case 400, 409, 413, 415, 422 -> new CatalogueException(HttpStatus.valueOf(status.value()),
					"CATALOGUE_REJECTED", message != null ? message : "The UNICHE Catalogue rejected the request.");
			// 5xx and anything unexpected: treat the Catalogue as unavailable, never as "allowed".
			default -> CatalogueException.unavailable(ex);
		};
	}

	/** The human-readable part of the Catalogue's error envelope, when there is one. */
	private static String catalogueMessage(RestClientResponseException ex) {
		try {
			CatalogueModel.Error error = ex.getResponseBodyAs(CatalogueModel.Error.class);
			return error != null ? error.message() : null;
		}
		catch (RuntimeException unreadable) {
			return null;
		}
	}

}
