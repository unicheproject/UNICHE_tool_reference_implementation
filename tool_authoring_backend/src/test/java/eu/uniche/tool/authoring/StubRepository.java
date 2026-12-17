package eu.uniche.tool.authoring;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import eu.uniche.tool.authoring.common.Sha256;

/**
 * Stands in for the UNICHE Repository in tests. It serves the endpoints the tool uses, over real
 * HTTP, with the shapes and status codes observed on the live service: assets with a current
 * version and files, search by a piece of the title, idempotent upload, two-step file upload.
 *
 * <p>Like {@link StubCatalogue} it records the {@code Authorization} header of every request, and it
 * can be told to fail.
 */
final class StubRepository {

	static final class StoredFile {

		final String id = UUID.randomUUID().toString();

		final String role;

		String mediaType;

		byte[] bytes;

		String status = "available";

		/** Overrides the size the Repository declares, to describe a file larger than it is. */
		Long declaredSize;

		StoredFile(String role, String mediaType, byte[] bytes) {
			this.role = role;
			this.mediaType = mediaType;
			this.bytes = bytes;
		}
	}

	static final class StoredAsset {

		final String id = UUID.randomUUID().toString();

		String versionId = UUID.randomUUID().toString();

		String ownerId;

		String visibility = "public";

		boolean readOnly;

		String source = "europeana";

		String externalUrl;

		JsonNode metadata;

		final List<StoredFile> files = new ArrayList<>();

		StoredFile file(String role) {
			return files.stream().filter(f -> f.role.equals(role)).findFirst().orElse(null);
		}
	}

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpServer server;

	final Map<String, StoredAsset> assets = new LinkedHashMap<>();

	private final Map<String, StoredAsset> byIdempotencyKey = new LinkedHashMap<>();

	private final Map<String, StoredFile> pendingUploads = new LinkedHashMap<>();

	/** The Authorization header of every request received, in order. */
	final List<String> authorizationHeaders = new CopyOnWriteArrayList<>();

	/** The Idempotency-Key of every upload request received, in order. */
	final List<String> idempotencyKeys = new CopyOnWriteArrayList<>();

	/** When set, every request is answered with this status instead of being served. */
	volatile int failWith = 0;

	/** When set, uploads of file bytes ({@code PUT /uploads/…}) fail with this status. */
	volatile int failFileUploadsWith = 0;

	/** When set, downloads return bytes that do not match the declared checksum. */
	volatile boolean corruptDownloads = false;

	/**
	 * When set, the next upload creates the asset and then answers {@code 500}, as when the answer
	 * of a successful request is lost on the way back. The asset is there; the tool does not know.
	 */
	volatile boolean failNextUploadAfterCreating = false;

	/** How long an upload takes, to let requests overlap in a test. */
	volatile long uploadDelayMillis = 0;

	StubRepository() {
		try {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/", this::handle);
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
		assets.clear();
		byIdempotencyKey.clear();
		pendingUploads.clear();
		authorizationHeaders.clear();
		idempotencyKeys.clear();
		failWith = 0;
		failFileUploadsWith = 0;
		corruptDownloads = false;
		failNextUploadAfterCreating = false;
		uploadDelayMillis = 0;
	}

	/** An imported record, as Europeana or ECCCH ones look: no owner, a primary file, maybe a thumbnail. */
	StoredAsset asset(String type, String title, String mediaType, byte[] primary, byte[] thumbnail) {
		StoredAsset asset = new StoredAsset();
		asset.metadata = JSON.readTree("""
				{"identity": {"type": "%s",
				              "title": [{"lang": "nl", "value": "%s (nl)"}, {"lang": "en", "value": "%s"}],
				              "creators": [{"name": "Ada Painter"}, {"name": "B. Sculptor"}]},
				 "rights": {"license": "http://creativecommons.org/licenses/by/4.0/"}}""".formatted(type, title, title));
		asset.externalUrl = "https://www.europeana.eu/item/" + asset.id;
		asset.files.add(new StoredFile("primary", mediaType, primary));
		if (thumbnail != null) {
			asset.files.add(new StoredFile("thumbnail", "image/png", thumbnail));
		}
		assets.put(asset.id, asset);
		return asset;
	}

	int requestCount() {
		return authorizationHeaders.size();
	}

	// --- HTTP ---

	private static final Pattern ASSET = Pattern.compile("/assets/([A-Za-z0-9-]+)");

	private static final Pattern VERSION_FILES = Pattern.compile("/assets/([A-Za-z0-9-]+)/versions/([A-Za-z0-9-]+)/files");

	private static final Pattern FILE = Pattern.compile("/files/([A-Za-z0-9-]+)");

	private static final Pattern UPLOAD = Pattern.compile("/uploads/([A-Za-z0-9-]+)");

	private void handle(HttpExchange exchange) throws IOException {
		try (exchange) {
			String authorization = exchange.getRequestHeaders().getFirst("Authorization");
			authorizationHeaders.add(authorization);
			String method = exchange.getRequestMethod();
			String path = exchange.getRequestURI().getPath();
			byte[] body = exchange.getRequestBody().readAllBytes();
			if (path.equals("/assets:upload")) {
				idempotencyKeys.add(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
			}
			if (failWith != 0) {
				send(exchange, failWith, "{\"title\":\"stub failure\"}");
				return;
			}
			if (authorization == null || !authorization.startsWith("Bearer ")) {
				send(exchange, 401, "{\"error_message\":\"security requirement is not satisfied\"}");
				return;
			}

			if (path.equals("/assets") && method.equals("GET")) {
				Map<String, String> query = query(exchange.getRequestURI().getRawQuery());
				String q = query.getOrDefault("q", "").toLowerCase();
				String type = query.get("type");
				List<Map<String, Object>> items = assets.values()
					.stream()
					.filter(a -> title(a).toLowerCase().contains(q))
					.filter(a -> type == null || type.equals(a.metadata.path("identity").path("type").asString()))
					.map(this::json)
					.toList();
				send(exchange, 200, JSON.writeValueAsString(Map.of("items", items)));
				return;
			}
			if (path.equals("/assets:upload") && method.equals("POST")) {
				upload(exchange, body);
				return;
			}
			Matcher versionFiles = VERSION_FILES.matcher(path);
			if (versionFiles.matches() && method.equals("POST")) {
				StoredAsset asset = assets.get(versionFiles.group(1));
				if (asset == null || !asset.versionId.equals(versionFiles.group(2))) {
					notFound(exchange);
					return;
				}
				JsonNode request = JSON.readTree(body);
				StoredFile file = new StoredFile(request.path("role").asString("primary"),
						request.path("mediaType").asString(), null);
				file.status = "pending";
				asset.files.add(file);
				String uploadId = UUID.randomUUID().toString();
				pendingUploads.put(uploadId, file);
				// The uploadUrl points at another host on purpose: the tool must not follow it.
				send(exchange, 201, JSON.writeValueAsString(Map.of("file", json(asset, file), "uploadId", uploadId,
						"uploadUrl", "http://evil.invalid/uploads/" + uploadId)));
				return;
			}
			Matcher upload = UPLOAD.matcher(path);
			if (upload.matches() && method.equals("PUT")) {
				StoredFile file = pendingUploads.get(upload.group(1));
				if (file == null) {
					notFound(exchange);
					return;
				}
				if (failFileUploadsWith != 0) {
					send(exchange, failFileUploadsWith, "{\"title\":\"stub failure\"}");
					return;
				}
				file.bytes = body;
				file.status = "available";
				pendingUploads.remove(upload.group(1));
				send(exchange, 204, "");
				return;
			}
			Matcher asset = ASSET.matcher(path);
			if (asset.matches() && method.equals("GET")) {
				StoredAsset found = assets.get(asset.group(1));
				if (found == null) {
					notFound(exchange);
				}
				else {
					send(exchange, 200, JSON.writeValueAsString(json(found)));
				}
				return;
			}
			Matcher file = FILE.matcher(path);
			if (file.matches() && method.equals("GET")) {
				StoredFile found = assets.values()
					.stream()
					.flatMap(a -> a.files.stream())
					.filter(f -> f.id.equals(file.group(1)) && f.bytes != null)
					.findFirst()
					.orElse(null);
				if (found == null) {
					notFound(exchange);
					return;
				}
				byte[] bytes = found.bytes.clone();
				if (corruptDownloads) {
					bytes[bytes.length - 1] ^= 1;
				}
				exchange.getResponseHeaders().add("Content-Type", found.mediaType);
				exchange.sendResponseHeaders(200, bytes.length);
				exchange.getResponseBody().write(bytes);
				return;
			}
			notFound(exchange);
		}
	}

	/** {@code POST /assets:upload}: the same key always answers with the asset the first call made. */
	private void upload(HttpExchange exchange, byte[] body) throws IOException {
		if (uploadDelayMillis > 0) {
			try {
				Thread.sleep(uploadDelayMillis);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}
		String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
		if (key == null) {
			send(exchange, 400, "{\"error_message\":\"Idempotency-Key (field required)\"}");
			return;
		}
		StoredAsset asset = byIdempotencyKey.get(key);
		if (asset == null) {
			Map<String, Part> parts = parts(body, exchange.getRequestHeaders().getFirst("Content-Type"));
			JsonNode metadata = JSON.readTree(parts.get("metadata").content);
			if (!metadata.path("identity").path("title").isArray()) {
				send(exchange, 400, "{\"error_message\":\"decode field \\\"identity\\\": invalid: title (field required)\"}");
				return;
			}
			Part file = parts.get("file");
			if (!Sha256.hex(file.content).equals(new String(parts.get("sha256").content, StandardCharsets.UTF_8))) {
				send(exchange, 409, "{\"title\":\"checksum mismatch\",\"code\":\"checksum_mismatch\"}");
				return;
			}
			asset = new StoredAsset();
			asset.metadata = metadata;
			asset.source = "local";
			asset.visibility = new String(parts.get("visibility").content, StandardCharsets.UTF_8);
			asset.files.add(new StoredFile("primary", file.contentType, file.content));
			assets.put(asset.id, asset);
			byIdempotencyKey.put(key, asset);
		}
		if (failNextUploadAfterCreating) {
			failNextUploadAfterCreating = false;
			send(exchange, 500, "{\"title\":\"stub failure after creating\",\"assetId\":\"" + asset.id + "\"}");
			return;
		}
		send(exchange, 201, JSON.writeValueAsString(json(asset)));
	}

	private record Part(String contentType, byte[] content) {
	}

	/** A multipart body, split into its named parts. Bytes survive the detour through ISO-8859-1. */
	private static Map<String, Part> parts(byte[] body, String contentTypeHeader) {
		String boundary = "--" + contentTypeHeader.substring(contentTypeHeader.indexOf("boundary=") + 9).replace("\"", "");
		String text = new String(body, StandardCharsets.ISO_8859_1);
		Map<String, Part> parts = new LinkedHashMap<>();
		for (String section : text.split(Pattern.quote(boundary))) {
			int split = section.indexOf("\r\n\r\n");
			if (split < 0) {
				continue;
			}
			String headers = section.substring(0, split);
			String content = section.substring(split + 4, section.length() - 2);
			Matcher name = Pattern.compile("name=\"([^\"]+)\"").matcher(headers);
			Matcher type = Pattern.compile("(?i)Content-Type: *([^\r\n;]+)").matcher(headers);
			if (name.find()) {
				parts.put(name.group(1),
						new Part(type.find() ? type.group(1).trim() : null, content.getBytes(StandardCharsets.ISO_8859_1)));
			}
		}
		return parts;
	}

	private static Map<String, String> query(String raw) {
		Map<String, String> query = new LinkedHashMap<>();
		if (raw != null) {
			for (String pair : raw.split("&")) {
				String[] kv = pair.split("=", 2);
				query.put(kv[0], java.net.URLDecoder.decode(kv.length > 1 ? kv[1] : "", StandardCharsets.UTF_8));
			}
		}
		return query;
	}

	private static String title(StoredAsset asset) {
		StringBuilder all = new StringBuilder();
		asset.metadata.path("identity").path("title").forEach(t -> all.append(t.path("value").asString("")).append('\n'));
		return all.toString();
	}

	private Map<String, Object> json(StoredAsset a) {
		Map<String, Object> version = new LinkedHashMap<>();
		version.put("id", a.versionId);
		version.put("assetId", a.id);
		version.put("metadata", a.metadata);
		// Large and of no use to the tool; it must never reach the tool's own answers.
		version.put("rawSource", "RAW-SOURCE-MARKER");
		version.put("files", a.files.stream().map(f -> json(a, f)).toList());
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("id", a.id);
		if (a.ownerId != null) {
			json.put("ownerId", a.ownerId);
		}
		json.put("visibility", a.visibility);
		json.put("readOnly", a.readOnly);
		json.put("source", a.source);
		json.put("currentVersionId", a.versionId);
		json.put("externalIds", a.externalUrl == null ? List.of()
				: List.of(Map.of("provider", "europeana", "identifier", "/x/" + a.id, "url", a.externalUrl)));
		json.put("currentVersion", version);
		return json;
	}

	private static Map<String, Object> json(StoredAsset a, StoredFile f) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("id", f.id);
		json.put("versionId", a.versionId);
		json.put("status", f.status);
		json.put("url", "http://evil.invalid/files/" + f.id);
		json.put("mediaType", f.mediaType);
		json.put("role", f.role);
		if (f.bytes != null) {
			json.put("sha256", Sha256.hex(f.bytes));
			json.put("sizeBytes", f.declaredSize != null ? f.declaredSize : f.bytes.length);
		}
		return json;
	}

	private static void notFound(HttpExchange exchange) throws IOException {
		send(exchange, 404, "{\"title\":\"asset not found\"}");
	}

	private static void send(HttpExchange exchange, int status, String json) throws IOException {
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", status >= 400 ? "application/problem+json" : "application/json");
		exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		if (bytes.length > 0) {
			exchange.getResponseBody().write(bytes);
		}
	}

}
