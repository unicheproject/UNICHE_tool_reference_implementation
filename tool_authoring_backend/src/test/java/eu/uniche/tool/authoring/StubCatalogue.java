package eu.uniche.tool.authoring;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stands in for the UNICHE Catalogue in tests. It serves the endpoints the tool uses, over real
 * HTTP, and applies the platform's authorization rule to whoever the bearer token names: platform
 * admin, manager of the organisation, member of the organisation (sees and edits only the projects
 * they created, while still a member), or curator of the project (sees and edits it).
 *
 * <p>With {@link #legacy} set it answers like a Catalogue older than the role model: no member
 * fields, no {@code permissions}, and only managers may change a project.
 *
 * <p>It also records the {@code Authorization} header of every request, which is how tests prove
 * that the tool forwards the user's own token.
 */
final class StubCatalogue {

	static final class Project {

		final UUID id;

		final UUID orgId;

		String name;

		final String slug;

		final String toolSlug;

		String status = "ACTIVE";

		byte[] image;

		Instant updatedAt = Instant.now();

		Project(UUID id, UUID orgId, String name, String slug, String toolSlug) {
			this.id = id;
			this.orgId = orgId;
			this.name = name;
			this.slug = slug;
			this.toolSlug = toolSlug;
		}
	}

	private record Organisation(UUID id, String name, byte[] image) {
	}

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpServer server;

	private final Map<UUID, Organisation> organisations = new LinkedHashMap<>();

	private final Map<UUID, Project> projects = new LinkedHashMap<>();

	private final Set<String> admins = new HashSet<>();

	private final Map<String, Set<UUID>> managers = new LinkedHashMap<>();

	private final Map<String, Set<UUID>> curators = new LinkedHashMap<>();

	private final Map<String, Set<UUID>> members = new LinkedHashMap<>();

	/** Who created each project (kept when they leave the organisation, as in the Catalogue). */
	private final Map<UUID, String> creators = new LinkedHashMap<>();

	/** Answer like a Catalogue from before the role model (see the class comment). */
	volatile boolean legacy = false;

	/** The Authorization header of every request received, in order. */
	final List<String> authorizationHeaders = new CopyOnWriteArrayList<>();

	/** When set, every request is answered with this status instead of being served. */
	volatile int failWith = 0;

	/** The last body sent to create a project, as received. */
	volatile JsonNode lastCreateRequest;

	StubCatalogue() {
		try {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/api/v1/", this::handle);
			server.start();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	String baseUrl() {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	// --- test data ---

	void reset() {
		organisations.clear();
		projects.clear();
		admins.clear();
		managers.clear();
		curators.clear();
		members.clear();
		creators.clear();
		legacy = false;
		authorizationHeaders.clear();
		failWith = 0;
		lastCreateRequest = null;
	}

	UUID organisation(String name, byte[] image) {
		UUID id = UUID.randomUUID();
		organisations.put(id, new Organisation(id, name, image));
		return id;
	}

	Project project(UUID orgId, String name, String toolSlug) {
		Project project = new Project(UUID.randomUUID(), orgId, name, name.toLowerCase().replace(' ', '-'), toolSlug);
		projects.put(project.id, project);
		return project;
	}

	void delete(UUID projectId) {
		projects.remove(projectId);
	}

	void admin(String subject) {
		admins.add(subject);
	}

	void manager(String subject, UUID orgId) {
		managers.computeIfAbsent(subject, key -> new HashSet<>()).add(orgId);
	}

	void curator(String subject, UUID projectId) {
		curators.computeIfAbsent(subject, key -> new HashSet<>()).add(projectId);
	}

	void member(String subject, UUID orgId) {
		members.computeIfAbsent(subject, key -> new HashSet<>()).add(orgId);
	}

	void leave(String subject, UUID orgId) {
		members.getOrDefault(subject, new HashSet<>()).remove(orgId);
	}

	void createdBy(UUID projectId, String subject) {
		creators.put(projectId, subject);
	}

	int requestCount() {
		return authorizationHeaders.size();
	}

	// --- the platform rule ---

	private boolean manages(String subject, UUID orgId) {
		return admins.contains(subject) || managers.getOrDefault(subject, Set.of()).contains(orgId);
	}

	private boolean isMember(String subject, UUID orgId) {
		return !legacy && members.getOrDefault(subject, Set.of()).contains(orgId);
	}

	private boolean isActiveCreator(String subject, Project project) {
		return subject.equals(creators.get(project.id)) && (isMember(subject, project.orgId) || manages(subject, project.orgId));
	}

	private boolean canSee(String subject, Project project) {
		return manages(subject, project.orgId) || curators.getOrDefault(subject, Set.of()).contains(project.id)
				|| isActiveCreator(subject, project);
	}

	/** Edit (title, image): every role that sees the project; before the role model, managers only. */
	private boolean canEdit(String subject, Project project) {
		return legacy ? manages(subject, project.orgId) : canSee(subject, project);
	}

	private boolean canCreate(String subject, UUID orgId) {
		return manages(subject, orgId) || isMember(subject, orgId);
	}

	private boolean canReach(String subject, UUID orgId) {
		return manages(subject, orgId) || isMember(subject, orgId)
				|| projects.values().stream().anyMatch(p -> p.orgId.equals(orgId) && canSee(subject, p));
	}

	// --- HTTP ---

	private static final Pattern ORGANISATION = Pattern.compile("/api/v1/organisations/([0-9a-f-]{36})(/image|/projects)?");

	private static final Pattern PROJECT = Pattern.compile("/api/v1/projects/([0-9a-f-]{36})(/image)?");

	private void handle(HttpExchange exchange) throws IOException {
		try (exchange) {
			String authorization = exchange.getRequestHeaders().getFirst("Authorization");
			authorizationHeaders.add(authorization);
			if (failWith != 0) {
				send(exchange, failWith, "{\"code\":\"BROKEN\",\"message\":\"stub failure\"}");
				return;
			}
			if (authorization == null || !authorization.startsWith("Bearer ")) {
				send(exchange, 401, "");
				return;
			}
			String subject = subjectOf(authorization.substring(7));
			String method = exchange.getRequestMethod();
			String path = exchange.getRequestURI().getPath();
			byte[] body = exchange.getRequestBody().readAllBytes();

			if (path.equals("/api/v1/me/authorization")) {
				Map<String, Object> answer = new LinkedHashMap<>(Map.of("subject", subject, "platformAdmin",
						admins.contains(subject), "managedOrganisations", managers.getOrDefault(subject, Set.of()),
						"projectMemberships", memberships(subject), "etag", "x", "ttlSeconds", 0));
				if (!legacy) {
					answer.put("memberOrganisations", members.getOrDefault(subject, Set.of()));
					answer.put("createdProjects", projects.values()
						.stream()
						.filter(p -> isActiveCreator(subject, p))
						.map(p -> Map.of("projectId", p.id, "orgId", p.orgId))
						.toList());
				}
				send(exchange, 200, JSON.writeValueAsString(answer));
				return;
			}
			if (path.equals("/api/v1/organisations")) {
				send(exchange, 200, JSON.writeValueAsString(organisations.values()
					.stream()
					.filter(org -> canReach(subject, org.id()))
					.map(StubCatalogue::json)
					.toList()));
				return;
			}
			Matcher org = ORGANISATION.matcher(path);
			if (org.matches()) {
				organisation(exchange, method, subject, UUID.fromString(org.group(1)), org.group(2), body);
				return;
			}
			Matcher project = PROJECT.matcher(path);
			if (project.matches()) {
				project(exchange, method, subject, UUID.fromString(project.group(1)), project.group(2), body);
				return;
			}
			notFound(exchange);
		}
	}

	private void organisation(HttpExchange exchange, String method, String subject, UUID orgId, String sub, byte[] body)
			throws IOException {
		Organisation organisation = organisations.get(orgId);
		if (organisation == null || !canReach(subject, orgId)) {
			notFound(exchange);
		}
		else if (sub == null) {
			send(exchange, 200, JSON.writeValueAsString(json(organisation)));
		}
		else if (sub.equals("/image")) {
			image(exchange, organisation.image());
		}
		else if (method.equals("GET")) {
			send(exchange, 200, JSON.writeValueAsString(projects.values()
				.stream()
				.filter(p -> p.orgId.equals(orgId) && canSee(subject, p))
				.map(p -> json(subject, p))
				.toList()));
		}
		else if (!canCreate(subject, orgId)) {
			forbidden(exchange);
		}
		else {
			JsonNode request = JSON.readTree(body);
			lastCreateRequest = request;
			String slug = request.get("slug").asString();
			if (projects.values().stream().anyMatch(p -> p.slug.equals(slug))) {
				send(exchange, 409, "{\"code\":\"CONFLICT\",\"message\":\"A project already uses the slug: " + slug + "\"}");
				return;
			}
			Project created = new Project(UUID.randomUUID(), orgId, request.get("name").asString(), slug,
					request.get("toolSlug").asString());
			projects.put(created.id, created);
			creators.put(created.id, subject);
			send(exchange, 201, JSON.writeValueAsString(json(subject, created)));
		}
	}

	private void project(HttpExchange exchange, String method, String subject, UUID projectId, String sub, byte[] body)
			throws IOException {
		Project project = projects.get(projectId);
		if (project == null || !canSee(subject, project)) {
			notFound(exchange);
			return;
		}
		boolean read = method.equals("GET");
		if (!read && !canEdit(subject, project)) {
			forbidden(exchange);
			return;
		}
		if (sub == null && read) {
			send(exchange, 200, JSON.writeValueAsString(json(subject, project)));
		}
		else if (sub == null) {
			project.name = JSON.readTree(body).get("name").asString();
			project.updatedAt = Instant.now();
			send(exchange, 200, JSON.writeValueAsString(json(subject, project)));
		}
		else if (read) {
			image(exchange, project.image);
		}
		else if (method.equals("DELETE")) {
			project.image = null;
			project.updatedAt = Instant.now();
			exchange.sendResponseHeaders(204, -1);
		}
		else {
			project.image = filePart(body);
			project.updatedAt = Instant.now();
			send(exchange, 200, JSON.writeValueAsString(json(subject, project)));
		}
	}

	private List<Map<String, Object>> memberships(String subject) {
		List<Map<String, Object>> list = new ArrayList<>();
		for (UUID projectId : curators.getOrDefault(subject, Set.of())) {
			Project project = projects.get(projectId);
			if (project != null) {
				list.add(Map.of("projectId", projectId, "orgId", project.orgId, "role", "CURATOR"));
			}
		}
		return list;
	}

	private static Map<String, Object> json(Organisation org) {
		return Map.of("id", org.id(), "name", org.name(), "slug", "org", "status", "ACTIVE", "hasImage",
				org.image() != null);
	}

	private Map<String, Object> json(String subject, Project p) {
		Map<String, Object> json = new LinkedHashMap<>(Map.of("id", p.id, "orgId", p.orgId, "name", p.name, "slug",
				p.slug, "status", p.status, "hasImage", p.image != null, "tool",
				Map.of("slug", p.toolSlug, "name", p.toolSlug), "updatedAt", p.updatedAt.toString(),
				"somethingTheToolDoesNotKnow", true));
		if (!legacy) {
			json.put("permissions", Map.of("edit", canEdit(subject, p), "delete", manages(subject, p.orgId),
					"inviteCurators", manages(subject, p.orgId) || isActiveCreator(subject, p)));
		}
		return json;
	}

	/** The content of the single file part of a multipart body. */
	private static byte[] filePart(byte[] body) {
		String text = new String(body, StandardCharsets.ISO_8859_1);
		int start = text.indexOf("\r\n\r\n") + 4;
		int end = text.lastIndexOf("\r\n--");
		return text.substring(start, end).getBytes(StandardCharsets.ISO_8859_1);
	}

	private static String subjectOf(String token) {
		String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
		return JSON.readTree(payload).get("sub").asString();
	}

	private static void image(HttpExchange exchange, byte[] image) throws IOException {
		if (image == null) {
			notFound(exchange);
			return;
		}
		exchange.getResponseHeaders().add("Content-Type", "image/png");
		exchange.sendResponseHeaders(200, image.length);
		exchange.getResponseBody().write(image);
	}

	private static void notFound(HttpExchange exchange) throws IOException {
		send(exchange, 404, "{\"code\":\"NOT_FOUND\",\"message\":\"Not found\"}");
	}

	private static void forbidden(HttpExchange exchange) throws IOException {
		send(exchange, 403, "{\"code\":\"FORBIDDEN\",\"message\":\"Not allowed for this user\"}");
	}

	private static void send(HttpExchange exchange, int status, String json) throws IOException {
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		if (bytes.length > 0) {
			exchange.getResponseBody().write(bytes);
		}
	}

}
