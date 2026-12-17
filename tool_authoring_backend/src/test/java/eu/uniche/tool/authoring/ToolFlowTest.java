package eu.uniche.tool.authoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.json.JsonMapper;

/**
 * The whole backend against stand-ins for its platform services: {@link TestIdp} signs the tokens,
 * {@link StubCatalogue} answers as the Catalogue would for each user, and {@link StubRepository} as
 * the Repository. The database is the
 * real PostgreSQL, in a schema created for this run and dropped afterwards, so the test needs the
 * {@code DB_*} variables the backend container has ({@code make backend-test}) and is skipped
 * without them.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
class ToolFlowTest {

	private static final String TOOL = "test-tool";

	private static final String SCHEMA = "test_" + UUID.randomUUID().toString().replace("-", "");

	private static final String ADMIN = "00000000-0000-4000-8000-0000000000a1";

	private static final String MANAGER = "00000000-0000-4000-8000-0000000000b2";

	private static final String CURATOR = "00000000-0000-4000-8000-0000000000c3";

	private static final String STRANGER = "00000000-0000-4000-8000-0000000000d4";

	/** The smallest thing the validator accepts as a PNG: the signature and some bytes. */
	private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4 };

	private static final byte[] OTHER_PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 9, 9, 9 };

	private static final TestIdp idp = new TestIdp();

	private static final StubCatalogue catalogue = new StubCatalogue();

	private static final StubRepository repository = new StubRepository();

	/** What the validator accepts as a binary glTF model: the magic word and some bytes. */
	private static final byte[] GLB = { 'g', 'l', 'T', 'F', 2, 0, 0, 0, 7, 7, 7, 7 };

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@TempDir
	static Path storageDir;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) throws SQLException {
		try (Connection connection = adminConnection()) {
			connection.createStatement().execute("CREATE SCHEMA " + SCHEMA);
		}
		String url = System.getenv("DB_URL");
		registry.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
		registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> TestIdp.ISSUER);
		registry.add("spring.security.oauth2.resourceserver.jwt.audiences", () -> TestIdp.AUDIENCE);
		registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", idp::jwkSetUri);
		registry.add("app.catalogue.base-url", catalogue::baseUrl);
		registry.add("app.repository.base-url", repository::baseUrl);
		registry.add("app.tool.slug", () -> TOOL);
		registry.add("app.storage.dir", () -> storageDir.toString());
		registry.add("app.assets.max-per-project", () -> 2);
		registry.add("app.cors.allowed-origins", () -> "http://authoring.test");
	}

	@AfterAll
	static void dropSchema() throws SQLException {
		try (Connection connection = adminConnection()) {
			connection.createStatement().execute("DROP SCHEMA " + SCHEMA + " CASCADE");
		}
	}

	private static Connection adminConnection() throws SQLException {
		return DriverManager.getConnection(System.getenv("DB_URL"), System.getenv("DB_USERNAME"),
				System.getenv("DB_PASSWORD"));
	}

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcClient jdbc;

	private UUID museum;

	private UUID otherOrg;

	private StubCatalogue.Project tour;

	private StubCatalogue.Project foreign;

	/**
	 * One museum with a tour of this tool and a project of another tool; an organisation nobody here
	 * belongs to. The admin is a platform admin, the manager manages the museum, the curator was
	 * given the tour, the stranger has nothing.
	 */
	@BeforeEach
	void platform() {
		jdbc.sql("DELETE FROM project_asset").update();
		jdbc.sql("DELETE FROM project").update();
		catalogue.reset();
		repository.reset();
		museum = catalogue.organisation("Test Museum", PNG);
		otherOrg = catalogue.organisation("Other Org", null);
		tour = catalogue.project(museum, "Roman Tour", TOOL);
		foreign = catalogue.project(museum, "Other Tool Project", "another-tool");
		catalogue.project(otherOrg, "Elsewhere", TOOL);
		catalogue.admin(ADMIN);
		catalogue.manager(MANAGER, museum);
		catalogue.curator(CURATOR, tour.id);
	}

	private static String tokenOf(String subject) {
		return idp.token(claims -> claims.subject(subject));
	}

	private static <B extends AbstractMockHttpServletRequestBuilder<B>> B as(String subject, B request) {
		return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenOf(subject));
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) {
		return request.contentType(MediaType.APPLICATION_JSON).content(JsonMapper.builder().build().writeValueAsString(body));
	}

	private record Title(String name) {
	}

	private record Description(String description) {
	}

	private record Publication(boolean published) {
	}

	private record NewProject(String name, String slug, String description) {
	}

	private boolean rowExists(UUID projectId) {
		return jdbc.sql("SELECT count(*) FROM project WHERE id = ? AND deleted_at IS NULL")
			.param(projectId)
			.query(Integer.class)
			.single() == 1;
	}

	private void publishTour() throws Exception {
		mvc.perform(json(as(MANAGER, put("/api/v1/projects/{id}/publication", tour.id)), new Publication(true)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.published").value(true));
	}

	// --- token forwarding ---

	@Test
	void theUsersOwnTokenIsForwardedToTheCatalogue() throws Exception {
		String token = tokenOf(CURATOR);
		mvc.perform(get("/api/v1/organisations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(status().isOk());
		assertThat(catalogue.authorizationHeaders).isNotEmpty().containsOnly("Bearer " + token);
	}

	// --- organisations ---

	@Test
	void organisationsAreThoseTheCatalogueLetsTheUserReach() throws Exception {
		mvc.perform(as(CURATOR, get("/api/v1/organisations")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].name").value("Test Museum"))
			.andExpect(jsonPath("$[0].hasImage").value(true))
			.andExpect(jsonPath("$[0].canManage").value(false));
		mvc.perform(as(MANAGER, get("/api/v1/organisations")))
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].canManage").value(true));
		mvc.perform(as(ADMIN, get("/api/v1/organisations"))).andExpect(jsonPath("$", hasSize(2)));
		mvc.perform(as(STRANGER, get("/api/v1/organisations"))).andExpect(jsonPath("$", hasSize(0)));
	}

	@Test
	void organisationImageIsPassedThrough() throws Exception {
		mvc.perform(as(CURATOR, get("/api/v1/organisations/{id}/image", museum)))
			.andExpect(status().isOk())
			.andExpect(content().contentType("image/png"))
			.andExpect(content().bytes(PNG));
		mvc.perform(as(ADMIN, get("/api/v1/organisations/{id}/image", otherOrg))).andExpect(status().isNotFound());
		mvc.perform(as(STRANGER, get("/api/v1/organisations/{id}", museum))).andExpect(status().isNotFound());
	}

	@Test
	void projectListHoldsOnlyThisToolsProjects() throws Exception {
		mvc.perform(as(MANAGER, get("/api/v1/organisations/{id}/projects", museum)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].name").value("Roman Tour"))
			.andExpect(jsonPath("$[0].canManage").value(true));
		// Listing provisions nothing; a project gets its row when it is opened.
		assertThat(rowExists(tour.id)).isFalse();
	}

	// --- access check and provisioning ---

	@Test
	void openingAProjectProvisionsItsCompanionRow() throws Exception {
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}", tour.id)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Roman Tour"))
			.andExpect(jsonPath("$.description").value(""))
			.andExpect(jsonPath("$.canManage").value(false));
		assertThat(rowExists(tour.id)).isTrue();
	}

	@Test
	void aProjectOfAnotherToolIsNotFoundEvenForItsManager() throws Exception {
		mvc.perform(as(MANAGER, get("/api/v1/projects/{id}", foreign.id))).andExpect(status().isNotFound());
		assertThat(rowExists(foreign.id)).isFalse();
	}

	@Test
	void aUserWithoutAccessGetsNotFoundAndCannotRetireTheProject() throws Exception {
		publishTour();
		mvc.perform(as(STRANGER, get("/api/v1/projects/{id}", tour.id))).andExpect(status().isNotFound());
		mvc.perform(as(STRANGER, get("/api/v1/projects/{id}/assets", tour.id))).andExpect(status().isNotFound());
		// The stranger's 404 means "no access", not "deleted": the project stays, and stays public.
		assertThat(rowExists(tour.id)).isTrue();
		mvc.perform(get("/api/v1/public/projects/{id}", tour.id)).andExpect(status().isOk());
	}

	@Test
	void aProjectDeletedElsewhereIsRetiredWhenItsManagerAsks() throws Exception {
		publishTour();
		catalogue.delete(tour.id);
		Thread.sleep(5100); // let the short access cache expire
		mvc.perform(as(MANAGER, get("/api/v1/projects/{id}", tour.id))).andExpect(status().isNotFound());
		assertThat(rowExists(tour.id)).isFalse();
		mvc.perform(get("/api/v1/public/projects/{id}", tour.id)).andExpect(status().isNotFound());
	}

	@Test
	void theManagersListRetiresRowsOfProjectsDeletedElsewhere() throws Exception {
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}", tour.id))).andExpect(status().isOk());
		catalogue.delete(tour.id);
		// A curator's list is partial, so it proves nothing about what was deleted.
		mvc.perform(as(CURATOR, get("/api/v1/organisations/{id}/projects", museum))).andExpect(status().isNotFound());
		assertThat(rowExists(tour.id)).isTrue();
		mvc.perform(as(MANAGER, get("/api/v1/organisations/{id}/projects", museum))).andExpect(jsonPath("$", hasSize(0)));
		assertThat(rowExists(tour.id)).isFalse();
	}

	@Test
	void whenTheCatalogueFailsNobodyIsAuthorizedAndNothingIsProvisioned() throws Exception {
		catalogue.failWith = 500;
		mvc.perform(as(MANAGER, get("/api/v1/projects/{id}", tour.id)))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("CATALOGUE_UNAVAILABLE"));
		mvc.perform(as(MANAGER, get("/api/v1/organisations"))).andExpect(status().isServiceUnavailable());
		assertThat(rowExists(tour.id)).isFalse();
	}

	@Test
	void projectRoutesNeedAToken() throws Exception {
		mvc.perform(get("/api/v1/organisations")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/projects/{id}", tour.id)).andExpect(status().isUnauthorized());
		mvc.perform(multipart("/api/v1/projects/{id}/assets", tour.id).file(new MockMultipartFile("file", PNG)))
			.andExpect(status().isUnauthorized());
		assertThat(catalogue.requestCount()).isZero();
	}

	// --- create ---

	@Test
	void aManagerCreatesAProjectForThisTool() throws Exception {
		mvc.perform(json(as(MANAGER, post("/api/v1/organisations/{id}/projects", museum)),
				new NewProject("  Evening Tour ", "evening-tour", "By torchlight.")))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.name").value("Evening Tour"))
			.andExpect(jsonPath("$.description").value("By torchlight."))
			.andExpect(jsonPath("$.canManage").value(true));
		// The tool slug is the backend's, from configuration; the browser never sends one.
		assertThat(catalogue.lastCreateRequest.get("toolSlug").asString()).isEqualTo(TOOL);
		assertThat(catalogue.lastCreateRequest.get("name").asString()).isEqualTo("Evening Tour");
	}

	@Test
	void aCuratorCannotCreateAndTheCataloguesRefusalIsPassedOn() throws Exception {
		mvc.perform(json(as(CURATOR, post("/api/v1/organisations/{id}/projects", museum)),
				new NewProject("Mine", "mine", null)))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.message").value("Manager of the organisation required"));
	}

	@Test
	void anInvalidSlugIsRefusedBeforeTheCatalogueIsAsked() throws Exception {
		mvc.perform(json(as(MANAGER, post("/api/v1/organisations/{id}/projects", museum)),
				new NewProject("Bad", "Not A Slug", null)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_SLUG"));
		assertThat(catalogue.requestCount()).isZero();
		mvc.perform(json(as(MANAGER, post("/api/v1/organisations/{id}/projects", museum)),
				new NewProject("Taken", "roman-tour", null)))
			.andExpect(status().isConflict());
	}

	// --- title, description, image ---

	@Test
	void aManagerRenamesInTheCatalogueAndACuratorIsRefusedThere() throws Exception {
		mvc.perform(json(as(MANAGER, put("/api/v1/projects/{id}/title", tour.id)), new Title("Roman Baths")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Roman Baths"));
		assertThat(tour.name).isEqualTo("Roman Baths");
		mvc.perform(json(as(CURATOR, put("/api/v1/projects/{id}/title", tour.id)), new Title("Hijacked")))
			.andExpect(status().isForbidden());
		assertThat(tour.name).isEqualTo("Roman Baths");
		mvc.perform(json(as(MANAGER, put("/api/v1/projects/{id}/title", tour.id)), new Title("  ")))
			.andExpect(status().isBadRequest());
	}

	@Test
	void anyoneWithAccessEditsTheDescriptionWhichStaysInTheTool() throws Exception {
		mvc.perform(json(as(CURATOR, put("/api/v1/projects/{id}/description", tour.id)),
				new Description("Line one.\nLine two.")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.description").value("Line one.\nLine two."));
		mvc.perform(as(MANAGER, get("/api/v1/organisations/{id}/projects", museum)))
			.andExpect(jsonPath("$[0].description").value("Line one.\nLine two."));
		mvc.perform(json(as(STRANGER, put("/api/v1/projects/{id}/description", tour.id)), new Description("x")))
			.andExpect(status().isNotFound());
	}

	@Test
	void theProjectImageLivesInTheCatalogue() throws Exception {
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/image", tour.id))).andExpect(status().isNotFound());
		mvc.perform(as(CURATOR, multipart("/api/v1/projects/{id}/image", tour.id)
			.file(new MockMultipartFile("file", "cover.png", "image/png", PNG)))).andExpect(status().isForbidden());
		mvc.perform(as(MANAGER, multipart("/api/v1/projects/{id}/image", tour.id)
			.file(new MockMultipartFile("file", "cover.png", "image/png", PNG))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasImage").value(true));
		assertThat(tour.image).isEqualTo(PNG);
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/image", tour.id)))
			.andExpect(status().isOk())
			.andExpect(content().bytes(PNG));
		mvc.perform(as(MANAGER, delete("/api/v1/projects/{id}/image", tour.id))).andExpect(status().isNoContent());
		assertThat(tour.image).isNull();
	}

	@Test
	void anArchivedProjectIsShownButNotChanged() throws Exception {
		tour.status = "ARCHIVED";
		mvc.perform(as(MANAGER, get("/api/v1/projects/{id}", tour.id)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.readOnly").value(true));
		mvc.perform(json(as(MANAGER, put("/api/v1/projects/{id}/description", tour.id)), new Description("x")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PROJECT_ARCHIVED"));
	}

	// --- publication and the public view ---

	@Test
	void onlyAManagerPublishesAndThePublicViewNeverAsksTheCatalogue() throws Exception {
		tour.image = PNG;
		mvc.perform(json(as(CURATOR, put("/api/v1/projects/{id}/description", tour.id)), new Description("Open daily.")))
			.andExpect(status().isOk());
		mvc.perform(get("/api/v1/public/projects")).andExpect(jsonPath("$", hasSize(0)));
		mvc.perform(get("/api/v1/public/projects/{id}", tour.id)).andExpect(status().isNotFound());

		mvc.perform(json(as(CURATOR, put("/api/v1/projects/{id}/publication", tour.id)), new Publication(true)))
			.andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/public/projects")).andExpect(jsonPath("$", hasSize(0)));

		publishTour();
		int catalogueCalls = catalogue.requestCount();
		mvc.perform(get("/api/v1/public/projects"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].name").value("Roman Tour"))
			.andExpect(jsonPath("$[0].organisation").value("Test Museum"))
			.andExpect(jsonPath("$[0].hasImage").value(true));
		mvc.perform(get("/api/v1/public/projects/{id}", tour.id))
			.andExpect(jsonPath("$.description").value("Open daily."));
		mvc.perform(get("/api/v1/public/projects/{id}/image", tour.id))
			.andExpect(status().isOk())
			.andExpect(content().bytes(PNG));
		assertThat(catalogue.requestCount()).as("public routes make no Catalogue call").isEqualTo(catalogueCalls);

		// A change in the Catalogue reaches the public copy through the manager's request.
		mvc.perform(as(MANAGER, multipart("/api/v1/projects/{id}/image", tour.id)
			.file(new MockMultipartFile("file", "new.png", "image/png", OTHER_PNG)))).andExpect(status().isOk());
		mvc.perform(json(as(MANAGER, put("/api/v1/projects/{id}/title", tour.id)), new Title("Roman Baths")))
			.andExpect(status().isOk());
		mvc.perform(get("/api/v1/public/projects/{id}/image", tour.id)).andExpect(content().bytes(OTHER_PNG));
		mvc.perform(get("/api/v1/public/projects/{id}", tour.id)).andExpect(jsonPath("$.name").value("Roman Baths"));

		mvc.perform(json(as(MANAGER, put("/api/v1/projects/{id}/publication", tour.id)), new Publication(false)))
			.andExpect(jsonPath("$.published").value(false));
		mvc.perform(get("/api/v1/public/projects")).andExpect(jsonPath("$", hasSize(0)));
		mvc.perform(get("/api/v1/public/projects/{id}/image", tour.id)).andExpect(status().isNotFound());
	}

	// --- assets ---

	@Test
	void assetsAreUploadedListedServedAndRemoved() throws Exception {
		String created = mvc
			.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
				.file(new MockMultipartFile("file", "../../etc/passwd.png", "text/plain", PNG))))
			.andExpect(status().isCreated())
			// The type is read from the bytes, and the name loses its path.
			.andExpect(jsonPath("$.contentType").value("image/png"))
			.andExpect(jsonPath("$.filename").value("passwd.png"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		String assetId = JsonMapper.builder().build().readTree(created).get("id").asString();

		mvc.perform(as(MANAGER, get("/api/v1/projects/{id}/assets", tour.id))).andExpect(jsonPath("$", hasSize(1)));
		mvc.perform(as(MANAGER, get("/api/v1/projects/{id}/assets/{asset}/content", tour.id, assetId)))
			.andExpect(status().isOk())
			.andExpect(content().contentType("image/png"))
			.andExpect(content().bytes(PNG));
		assertThat(Files.exists(storageDir.resolve("projects").resolve(tour.id.toString()).resolve(assetId))).isTrue();

		// Knowing the ids is not enough: no access to the project, no asset.
		mvc.perform(as(STRANGER, get("/api/v1/projects/{id}/assets/{asset}/content", tour.id, assetId)))
			.andExpect(status().isNotFound());
		// And the public route serves it only while the project is published.
		mvc.perform(get("/api/v1/public/projects/{id}/assets/{asset}/content", tour.id, assetId))
			.andExpect(status().isNotFound());
		publishTour();
		mvc.perform(get("/api/v1/public/projects/{id}/assets/{asset}/content", tour.id, assetId))
			.andExpect(status().isOk())
			.andExpect(content().bytes(PNG));
		mvc.perform(get("/api/v1/public/projects/{id}", tour.id)).andExpect(jsonPath("$.assets", hasSize(1)));

		mvc.perform(as(CURATOR, delete("/api/v1/projects/{id}/assets/{asset}", tour.id, assetId)))
			.andExpect(status().isNoContent());
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets", tour.id))).andExpect(jsonPath("$", hasSize(0)));
		assertThat(Files.exists(storageDir.resolve("projects").resolve(tour.id.toString()).resolve(assetId))).isFalse();
	}

	@Test
	void uploadsThatAreNotImagesOrExceedTheLimitsAreRefused() throws Exception {
		mvc.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
			.file(new MockMultipartFile("file", "evil.png", "image/png", "<svg onload=alert(1)>".getBytes()))))
			.andExpect(status().isUnsupportedMediaType())
			.andExpect(jsonPath("$.code").value("UNSUPPORTED_IMAGE"));
		mvc.perform(as(CURATOR,
				multipart("/api/v1/projects/{id}/assets", tour.id).file(new MockMultipartFile("file", new byte[0]))))
			.andExpect(status().isBadRequest());
		for (int i = 0; i < 2; i++) {
			mvc.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
				.file(new MockMultipartFile("file", "a.png", "image/png", PNG)))).andExpect(status().isCreated());
		}
		mvc.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
			.file(new MockMultipartFile("file", "a.png", "image/png", PNG))))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TOO_MANY_ASSETS"));
	}

	// --- asset kinds and the UNICHE Repository ---

	private record Import(String repositoryAssetId) {
	}

	private static final String METADATA = """
			{"identity": {"type": "%s", "title": [{"lang": "en", "value": "%s"}]},
			 "rights": {"license": "http://creativecommons.org/publicdomain/zero/1.0/"}}""";

	private static MockHttpServletRequestBuilder exportRequest(String subject, UUID projectId, String assetId,
			String type, String title, String visibility) {
		String body = "{\"metadata\": " + METADATA.formatted(type, title) + ", \"visibility\": \"" + visibility + "\"}";
		return as(subject, post("/api/v1/projects/{id}/assets/{asset}/export", projectId, assetId))
			.contentType(MediaType.APPLICATION_JSON)
			.content(body);
	}

	private String idOf(String json) {
		return JSON.readTree(json).get("id").asString();
	}

	private String uploadPng(String subject) throws Exception {
		return idOf(mvc
			.perform(as(subject, multipart("/api/v1/projects/{id}/assets", tour.id)
				.file(new MockMultipartFile("file", "own.png", "image/png", PNG))))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString());
	}

	private String importAsset(String subject, String repositoryAssetId) throws Exception {
		return idOf(mvc
			.perform(json(as(subject, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(repositoryAssetId)))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString());
	}

	@Test
	void theKindsOfAssetAreServedToTheFrontend() throws Exception {
		mvc.perform(as(CURATOR, get("/api/v1/asset-kinds")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[0].name").value("image"))
			.andExpect(jsonPath("$[0].requiresThumbnail").value(false))
			.andExpect(jsonPath("$[1].name").value("3d"))
			.andExpect(jsonPath("$[1].repositoryType").value("3d"))
			.andExpect(jsonPath("$[1].requiresThumbnail").value(true));
		mvc.perform(get("/api/v1/asset-kinds")).andExpect(status().isUnauthorized());
	}

	@Test
	void a3dModelIsUploadedOnlyWithAThumbnail() throws Exception {
		mvc.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
			.file(new MockMultipartFile("file", "bottle.glb", "model/gltf-binary", GLB))
			.param("kind", "3d")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("THUMBNAIL_REQUIRED"));
		// A model is not an image, and an image is not a model, whatever the names say.
		mvc.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
			.file(new MockMultipartFile("file", "bottle.png", "image/png", GLB))))
			.andExpect(status().isUnsupportedMediaType());
		mvc.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
			.file(new MockMultipartFile("file", "bottle.glb", "model/gltf-binary", PNG))
			.file(new MockMultipartFile("thumbnail", "t.png", "image/png", PNG))
			.param("kind", "3d")))
			.andExpect(status().isUnsupportedMediaType());
		mvc.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
			.file(new MockMultipartFile("file", "bottle.glb", "model/gltf-binary", GLB))
			.file(new MockMultipartFile("thumbnail", "t.png", "image/png", GLB))
			.param("kind", "3d")))
			.andExpect(status().isUnsupportedMediaType());

		String id = idOf(mvc
			.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
				.file(new MockMultipartFile("file", "bottle.glb", "application/octet-stream", GLB))
				.file(new MockMultipartFile("thumbnail", "t.png", "image/png", OTHER_PNG))
				.param("kind", "3d")))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.kind").value("3d"))
			.andExpect(jsonPath("$.contentType").value("model/gltf-binary"))
			.andExpect(jsonPath("$.hasThumbnail").value(true))
			.andExpect(jsonPath("$.repository").doesNotExist())
			.andReturn()
			.getResponse()
			.getContentAsString());
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/content", tour.id, id)))
			.andExpect(content().bytes(GLB));
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/thumbnail", tour.id, id)))
			.andExpect(content().contentType("image/png"))
			.andExpect(content().bytes(OTHER_PNG));
		publishTour();
		mvc.perform(get("/api/v1/public/projects/{id}", tour.id))
			.andExpect(jsonPath("$.assets[0].kind").value("3d"))
			.andExpect(jsonPath("$.assets[0].hasThumbnail").value(true));
		mvc.perform(get("/api/v1/public/projects/{id}/assets/{asset}/thumbnail", tour.id, id))
			.andExpect(content().bytes(OTHER_PNG));

		mvc.perform(as(CURATOR, delete("/api/v1/projects/{id}/assets/{asset}", tour.id, id)))
			.andExpect(status().isNoContent());
		assertThat(storageDir.resolve("projects").resolve(tour.id.toString()).toFile().list()).isEmpty();
	}

	@Test
	void searchAsksTheRepositoryAsTheUserAndAnswersOnlyWhatTheListNeeds() throws Exception {
		StubRepository.StoredAsset milkmaid = repository.asset("image", "The Milkmaid", "image/jpeg", PNG, OTHER_PNG);
		repository.asset("3d", "Milk Bottle", "model/gltf-binary", GLB, PNG);
		String token = tokenOf(CURATOR);

		String answer = mvc
			.perform(get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", " milk ")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(status().isOk())
			// Images only, unless another kind is asked for.
			.andExpect(jsonPath("$.items", hasSize(1)))
			.andExpect(jsonPath("$.items[0].id").value(milkmaid.id))
			// English wins among the titles.
			.andExpect(jsonPath("$.items[0].title").value("The Milkmaid"))
			.andExpect(jsonPath("$.items[0].creators").value("Ada Painter; B. Sculptor"))
			.andExpect(jsonPath("$.items[0].license").value("http://creativecommons.org/licenses/by/4.0/"))
			.andExpect(jsonPath("$.items[0].source").value("europeana"))
			.andExpect(jsonPath("$.items[0].hasPreview").value(true))
			.andExpect(jsonPath("$.items[0].blocked").doesNotExist())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(answer).doesNotContain("RAW-SOURCE-MARKER").doesNotContain("evil.invalid");
		assertThat(repository.authorizationHeaders).containsOnly("Bearer " + token);

		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "milk").param("kind", "3d")))
			.andExpect(jsonPath("$.items", hasSize(1)))
			.andExpect(jsonPath("$.items[0].title").value("Milk Bottle"))
			.andExpect(jsonPath("$.items[0].type").value("3d"));
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "nothing like it")))
			.andExpect(jsonPath("$.items", hasSize(0)));

		// The preview is the thumbnail, fetched by this backend.
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets/{asset}/preview", tour.id, milkmaid.id)))
			.andExpect(status().isOk())
			.andExpect(content().contentType("image/png"))
			.andExpect(content().bytes(OTHER_PNG));

		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "  ")))
			.andExpect(status().isBadRequest());
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "milk").param("kind", "video")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("UNKNOWN_KIND"));
		// No project, no search: the tool is not a way into the Repository.
		int calls = repository.requestCount();
		mvc.perform(as(STRANGER, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "milk")))
			.andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "milk"))
			.andExpect(status().isUnauthorized());
		assertThat(repository.requestCount()).isEqualTo(calls);
	}

	@Test
	void importCopiesTheFileAndRecordsWhereItCameFrom() throws Exception {
		StubRepository.StoredAsset milkmaid = repository.asset("image", "The Milkmaid", "image/png", PNG, OTHER_PNG);

		String created = mvc
			.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(milkmaid.id)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.kind").value("image"))
			.andExpect(jsonPath("$.filename").value("The Milkmaid.png"))
			.andExpect(jsonPath("$.repository.assetId").value(milkmaid.id))
			.andExpect(jsonPath("$.repository.direction").value("imported"))
			.andExpect(jsonPath("$.repository.linkedByYou").value(true))
			.andExpect(jsonPath("$.repository.attribution.title").value("The Milkmaid"))
			.andExpect(jsonPath("$.repository.attribution.creators").value("Ada Painter; B. Sculptor"))
			.andExpect(jsonPath("$.repository.attribution.license").value("http://creativecommons.org/licenses/by/4.0/"))
			.andExpect(jsonPath("$.repository.attribution.source").value("europeana"))
			.andExpect(jsonPath("$.repository.attribution.url").value(milkmaid.externalUrl))
			.andReturn()
			.getResponse()
			.getContentAsString();
		String assetId = idOf(created);

		// A local copy: served from the tool's storage, with the identity of what was copied.
		mvc.perform(as(MANAGER, get("/api/v1/projects/{id}/assets/{asset}/content", tour.id, assetId)))
			.andExpect(content().bytes(PNG));
		assertThat(Files.exists(storageDir.resolve("projects").resolve(tour.id.toString()).resolve(assetId))).isTrue();
		assertThat(jdbc.sql("SELECT repository_version_id || '/' || repository_file_id || '/' || repository_sha256 || '/' || repository_linked_by FROM project_asset WHERE id = ?")
			.param(UUID.fromString(assetId))
			.query(String.class)
			.single()).isEqualTo(milkmaid.versionId + "/" + milkmaid.file("primary").id + "/"
					+ eu.uniche.tool.authoring.common.Sha256.hex(PNG) + "/" + CURATOR);
		// Somebody else sees the link, but not as their own.
		mvc.perform(as(MANAGER, get("/api/v1/projects/{id}/assets", tour.id)))
			.andExpect(jsonPath("$[0].repository.linkedByYou").value(false));

		// Once per project.
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "milkmaid")))
			.andExpect(jsonPath("$.items[0].blocked").value("Already in this project."));
		mvc.perform(json(as(MANAGER, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(milkmaid.id)))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALREADY_IMPORTED"));

		// The public view shows the attribution from the tool's own copy of it.
		publishTour();
		int calls = repository.requestCount();
		mvc.perform(get("/api/v1/public/projects/{id}", tour.id))
			.andExpect(jsonPath("$.assets[0].attribution.title").value("The Milkmaid"))
			.andExpect(jsonPath("$.assets[0].attribution.license").value("http://creativecommons.org/licenses/by/4.0/"));
		mvc.perform(get("/api/v1/public/projects/{id}/assets/{asset}/content", tour.id, assetId))
			.andExpect(content().bytes(PNG));

		// Removing the copy is local: the Repository is not even asked, and keeps its asset.
		mvc.perform(as(CURATOR, delete("/api/v1/projects/{id}/assets/{asset}", tour.id, assetId)))
			.andExpect(status().isNoContent());
		assertThat(repository.requestCount()).as("no Repository call from public routes or delete").isEqualTo(calls);
		assertThat(repository.assets).containsKey(milkmaid.id);
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets", tour.id))).andExpect(jsonPath("$", hasSize(0)));
	}

	@Test
	void importingA3dModelBringsItsThumbnail() throws Exception {
		StubRepository.StoredAsset bottle = repository.asset("3d", "Ink Bottle", "model/gltf-binary", GLB, OTHER_PNG);
		StubRepository.StoredAsset bare = repository.asset("3d", "Bare Model", "model/gltf-binary", GLB, null);

		String assetId = importAsset(CURATOR, bottle.id);
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets", tour.id)))
			.andExpect(jsonPath("$[0].kind").value("3d"))
			.andExpect(jsonPath("$[0].filename").value("Ink Bottle.glb"))
			.andExpect(jsonPath("$[0].hasThumbnail").value(true));
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/content", tour.id, assetId)))
			.andExpect(content().bytes(GLB));
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/thumbnail", tour.id, assetId)))
			.andExpect(content().bytes(OTHER_PNG));

		// Without a thumbnail at the Repository there is nothing to show; the tool makes none up.
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "bare").param("kind", "3d")))
			.andExpect(jsonPath("$.items[0].blocked").value("It has no thumbnail image."));
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(bare.id)))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("NOT_IMPORTABLE"));
	}

	@Test
	void anImportThatCannotBeTrustedStoresNothing() throws Exception {
		StubRepository.StoredAsset milkmaid = repository.asset("image", "The Milkmaid", "image/png", PNG, null);
		StubRepository.StoredAsset huge = repository.asset("image", "Huge", "image/png", PNG, null);
		huge.file("primary").declaredSize = 999_999_999L;
		StubRepository.StoredAsset disguised = repository.asset("image", "Disguised", "image/png",
				"<svg onload=alert(1)>".getBytes(), null);
		StubRepository.StoredAsset video = repository.asset("video", "A Film", "video/mp4", PNG, null);

		// Bytes that do not match the checksum the Repository declared.
		repository.corruptDownloads = true;
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(milkmaid.id)))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("REPOSITORY_UNAVAILABLE"));
		repository.corruptDownloads = false;

		// Too large by the Repository's own account: refused before a byte is downloaded.
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(huge.id)))
			.andExpect(status().isUnprocessableContent());
		// Declared as an image, but the bytes say otherwise.
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(disguised.id)))
			.andExpect(status().isUnsupportedMediaType());
		// A type the tool has no kind for.
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(video.id)))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("UNSUPPORTED_KIND"));
		// Unknown at the Repository, or an id that is no id.
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)),
				new Import(UUID.randomUUID().toString())))
			.andExpect(status().isNotFound());
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import("../../admin")))
			.andExpect(status().isNotFound());
		// The Repository is down: that is a 503, and never "nothing found".
		repository.failWith = 500;
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(milkmaid.id)))
			.andExpect(status().isServiceUnavailable());
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "milk")))
			.andExpect(status().isServiceUnavailable());
		// A token the Repository refuses is told apart from a Repository that is down: retrying
		// does not help, signing in again may. It is not this API's own 401, which would send the
		// browser to the IdP in the middle of what the user was doing.
		repository.failWith = 401;
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "milk")))
			.andExpect(status().isBadGateway())
			.andExpect(jsonPath("$.code").value("REPOSITORY_AUTH_REJECTED"));
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(milkmaid.id)))
			.andExpect(status().isBadGateway())
			.andExpect(jsonPath("$.code").value("REPOSITORY_AUTH_REJECTED"));
		repository.failWith = 0;

		// The project itself never needed the Repository, and nothing was stored.
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets", tour.id))).andExpect(jsonPath("$", hasSize(0)));
		assertThat(storageDir.resolve("projects").resolve(tour.id.toString()).toFile().list()).isNullOrEmpty();
	}

	@Test
	void theRepositoryInfoIsReadLiveAndSurvivesTheAssetDisappearing() throws Exception {
		StubRepository.StoredAsset milkmaid = repository.asset("image", "The Milkmaid", "image/png", PNG, null);
		String imported = importAsset(CURATOR, milkmaid.id);
		String own = uploadPng(CURATOR);

		String info = mvc.perform(as(MANAGER, get("/api/v1/projects/{id}/assets/{asset}/repository", tour.id, imported)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.available").value(true))
			.andExpect(jsonPath("$.assetId").value(milkmaid.id))
			.andExpect(jsonPath("$.source").value("europeana"))
			.andExpect(jsonPath("$.readOnly").value(false))
			.andExpect(jsonPath("$.ownedByYou").value(false))
			.andExpect(jsonPath("$.newerVersion").value(false))
			.andExpect(jsonPath("$.externalIds[0].url").value(milkmaid.externalUrl))
			// The metadata is passed on whole, every language of it.
			.andExpect(jsonPath("$.metadata.identity.title", hasSize(2)))
			.andExpect(jsonPath("$.metadata.rights.license").value("http://creativecommons.org/licenses/by/4.0/"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(info).doesNotContain("RAW-SOURCE-MARKER");

		// The Repository moves on; the copy stays what it was and the tool says so.
		milkmaid.versionId = UUID.randomUUID().toString();
		milkmaid.ownerId = CURATOR;
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/repository", tour.id, imported)))
			.andExpect(jsonPath("$.newerVersion").value(true))
			.andExpect(jsonPath("$.ownedByYou").value(true));

		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/repository", tour.id, own)))
			.andExpect(status().isNotFound());
		mvc.perform(as(STRANGER, get("/api/v1/projects/{id}/assets/{asset}/repository", tour.id, imported)))
			.andExpect(status().isNotFound());

		repository.failWith = 503;
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/repository", tour.id, imported)))
			.andExpect(status().isServiceUnavailable());
		repository.failWith = 0;

		// Deleted at the Repository: the copy and its attribution remain.
		repository.assets.remove(milkmaid.id);
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/repository", tour.id, imported)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.available").value(false));
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/content", tour.id, imported)))
			.andExpect(content().bytes(PNG));
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets", tour.id)))
			.andExpect(jsonPath("$[0].repository.attribution.title").value("The Milkmaid"));
	}

	@Test
	void exportCreatesTheAssetOnceAndLinksIt() throws Exception {
		String assetId = uploadPng(CURATOR);
		String token = tokenOf(CURATOR);

		// What the tool checks itself, before the Repository is asked.
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", " ", "private")).andExpect(status().isBadRequest());
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "3d", "A title", "private")).andExpect(status().isBadRequest());
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", "A title", "secret")).andExpect(status().isBadRequest());
		mvc.perform(exportRequest(STRANGER, tour.id, assetId, "image", "A title", "private")).andExpect(status().isNotFound());
		assertThat(repository.requestCount()).isZero();

		// The first attempt fails at the Repository. Nothing is linked.
		repository.failWith = 502;
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", "Our Vase", "private"))
			.andExpect(status().isServiceUnavailable());
		repository.failWith = 0;
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets", tour.id)))
			.andExpect(jsonPath("$[0].repository").doesNotExist())
			.andExpect(jsonPath("$[0].pendingExport.title").value("Our Vase"))
			.andExpect(jsonPath("$[0].pendingExport.visibility").value("private"));

		// The retry succeeds, with the same idempotency key and the user's token.
		mvc.perform(post("/api/v1/projects/{id}/assets/{asset}/export", tour.id, assetId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"metadata\": " + METADATA.formatted("image", "Our Vase") + "}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.asset.repository.direction").value("exported"))
			.andExpect(jsonPath("$.asset.repository.linkedByYou").value(true))
			.andExpect(jsonPath("$.asset.repository.attribution.title").value("Our Vase"))
			.andExpect(jsonPath("$.asset.repository.attribution.source").value("local"))
			.andExpect(jsonPath("$.asset.pendingExport").doesNotExist())
			.andExpect(jsonPath("$.visibility").value("private"))
			.andExpect(jsonPath("$.resumed").value(true));
		assertThat(repository.idempotencyKeys).hasSize(2);
		assertThat(repository.idempotencyKeys.get(0)).isNotBlank().isEqualTo(repository.idempotencyKeys.get(1));
		assertThat(repository.authorizationHeaders).contains("Bearer " + token);
		assertThat(repository.assets).hasSize(1);
		StubRepository.StoredAsset exported = repository.assets.values().iterator().next();
		assertThat(exported.file("primary").bytes).isEqualTo(PNG);
		assertThat(exported.file("primary").mediaType).isEqualTo("image/png");
		// Private unless the user chose otherwise.
		assertThat(exported.visibility).isEqualTo("private");

		// It is linked now: no second export, and the info popup has something to show.
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", "Our Vase", "private"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALREADY_LINKED"));
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets/{asset}/repository", tour.id, assetId)))
			.andExpect(jsonPath("$.available").value(true))
			.andExpect(jsonPath("$.metadata.identity.title[0].value").value("Our Vase"));

		// Removing the project's copy leaves the exported asset where it is.
		mvc.perform(as(CURATOR, delete("/api/v1/projects/{id}/assets/{asset}", tour.id, assetId)))
			.andExpect(status().isNoContent());
		assertThat(repository.assets).hasSize(1);
	}

	@Test
	void exportingA3dModelSendsItsThumbnailAndResumesWhenThatFails() throws Exception {
		String assetId = idOf(mvc
			.perform(as(CURATOR, multipart("/api/v1/projects/{id}/assets", tour.id)
				.file(new MockMultipartFile("file", "bottle.glb", "model/gltf-binary", GLB))
				.file(new MockMultipartFile("thumbnail", "t.png", "image/png", OTHER_PNG))
				.param("kind", "3d")))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString());

		// The model arrives, the thumbnail does not: the asset is not linked yet.
		repository.failFileUploadsWith = 500;
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "3d", "Our Bottle", "public"))
			.andExpect(status().isServiceUnavailable());
		repository.failFileUploadsWith = 0;
		assertThat(repository.assets).hasSize(1);

		// The retry finds the asset it already made and only completes it.
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "3d", "Our Bottle", "public"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.asset.repository.direction").value("exported"))
			.andExpect(jsonPath("$.visibility").value("public"));
		assertThat(repository.assets).hasSize(1);
		StubRepository.StoredAsset exported = repository.assets.values().iterator().next();
		assertThat(exported.visibility).isEqualTo("public");
		assertThat(exported.file("primary").bytes).isEqualTo(GLB);
		assertThat(exported.files.stream().filter(f -> f.role.equals("thumbnail") && f.bytes != null).map(f -> f.bytes))
			.containsExactly(OTHER_PNG);
	}

	@Test
	void searchTellsWhyAResultCannotBeImported() throws Exception {
		StubRepository.StoredAsset processing = repository.asset("image", "Vase being processed", "image/png", PNG, null);
		processing.file("primary").status = "pending";
		StubRepository.StoredAsset empty = repository.asset("image", "Vase without file", "image/png", PNG, null);
		empty.files.clear();
		StubRepository.StoredAsset scan = repository.asset("image", "Vase scan", "image/tiff", PNG, null);
		StubRepository.StoredAsset fine = repository.asset("image", "Vase ok", "image/png", PNG, null);
		importAsset(CURATOR, fine.id);

		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/repository/assets", tour.id).param("q", "vase")))
			.andExpect(jsonPath("$.items[?(@.id == '%s')].blockedCode".formatted(processing.id)).value("FILE_PENDING"))
			.andExpect(jsonPath("$.items[?(@.id == '%s')].blocked".formatted(processing.id))
				.value("Its file is still being uploaded to the UNICHE Repository. Try again later."))
			.andExpect(jsonPath("$.items[?(@.id == '%s')].blockedCode".formatted(empty.id)).value("FILE_MISSING"))
			.andExpect(jsonPath("$.items[?(@.id == '%s')].blockedCode".formatted(scan.id)).value("UNSUPPORTED_TYPE"))
			.andExpect(jsonPath("$.items[?(@.id == '%s')].blockedCode".formatted(fine.id)).value("ALREADY_IMPORTED"));
		mvc.perform(json(as(CURATOR, post("/api/v1/projects/{id}/assets/import", tour.id)), new Import(processing.id)))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.message").value(
					"This asset cannot be imported. Its file is still being uploaded to the UNICHE Repository. Try again later."));
	}

	@Test
	void anExportWhoseAnswerWasLostIsResumedWithItsOwnValuesNeverWithChangedOnes() throws Exception {
		String assetId = uploadPng(CURATOR);

		// The Repository creates the asset, but its answer does not arrive.
		repository.failNextUploadAfterCreating = true;
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", "First Title", "private"))
			.andExpect(status().isServiceUnavailable());
		assertThat(repository.assets).hasSize(1);
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets", tour.id)))
			.andExpect(jsonPath("$[0].repository").doesNotExist())
			.andExpect(jsonPath("$[0].pendingExport.title").value("First Title"))
			.andExpect(jsonPath("$[0].pendingExport.visibility").value("private"))
			.andExpect(jsonPath("$[0].pendingExport.startedAt").isNotEmpty());

		// Changed values would come back as the first ones: refused, without asking the Repository.
		int calls = repository.requestCount();
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", "Second Title", "public"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("EXPORT_PENDING"));
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", "First Title", "public"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("EXPORT_PENDING"));
		assertThat(repository.requestCount()).isEqualTo(calls);

		// Resuming sends the original request again under the same key and finds the asset.
		mvc.perform(as(CURATOR, post("/api/v1/projects/{id}/assets/{asset}/export", tour.id, assetId))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"resume\": true}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.resumed").value(true))
			.andExpect(jsonPath("$.visibility").value("private"))
			.andExpect(jsonPath("$.asset.repository.attribution.title").value("First Title"))
			.andExpect(jsonPath("$.asset.pendingExport").doesNotExist());
		assertThat(repository.assets).hasSize(1);
		assertThat(repository.idempotencyKeys).hasSize(2);
		assertThat(repository.idempotencyKeys.get(1)).as("the same key as the lost attempt").isEqualTo(repository.idempotencyKeys.get(0));
	}

	@Test
	void resumingNeedsAnUnfinishedExport() throws Exception {
		String assetId = uploadPng(CURATOR);
		mvc.perform(as(CURATOR, post("/api/v1/projects/{id}/assets/{asset}/export", tour.id, assetId))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"resume\": true}"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("NOTHING_TO_RESUME"));
		assertThat(repository.requestCount()).isZero();
	}

	@Test
	void aFirstExportTheRepositoryRefusesCanBeCorrected() throws Exception {
		String assetId = uploadPng(CURATOR);

		// A clear refusal of the first attempt: nothing was created, so nothing is pending.
		repository.failWith = 400;
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", "Bad Title", "private"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("REPOSITORY_REJECTED"));
		repository.failWith = 0;
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets", tour.id)))
			.andExpect(jsonPath("$[0].pendingExport").doesNotExist());

		// The corrected export is a new one, with a new key, and the new values.
		mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", "Good Title", "public"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.resumed").value(false))
			.andExpect(jsonPath("$.visibility").value("public"))
			.andExpect(jsonPath("$.asset.repository.attribution.title").value("Good Title"));
		assertThat(repository.idempotencyKeys).hasSize(2).doesNotHaveDuplicates();
		assertThat(repository.assets).hasSize(1);
	}

	@Test
	void simultaneousExportsOfOneAssetCreateOneRepositoryAsset() throws Exception {
		String assetId = uploadPng(CURATOR);
		repository.uploadDelayMillis = 300;
		int parallel = 6;
		java.util.concurrent.CyclicBarrier start = new java.util.concurrent.CyclicBarrier(parallel);
		java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(parallel);
		try {
			java.util.List<java.util.concurrent.Future<Integer>> results = new java.util.ArrayList<>();
			for (int i = 0; i < parallel; i++) {
				results.add(pool.submit(() -> {
					start.await();
					return mvc.perform(exportRequest(CURATOR, tour.id, assetId, "image", "Same Vase", "private"))
						.andReturn()
						.getResponse()
						.getStatus();
				}));
			}
			for (java.util.concurrent.Future<Integer> result : results) {
				// Each one either did the export or found it done (409 ALREADY_LINKED).
				assertThat(result.get()).isIn(200, 409);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(repository.idempotencyKeys).isNotEmpty();
		assertThat(new java.util.HashSet<>(repository.idempotencyKeys)).as("one key for all attempts").hasSize(1);
		assertThat(repository.assets).hasSize(1);
		mvc.perform(as(CURATOR, get("/api/v1/projects/{id}/assets", tour.id)))
			.andExpect(jsonPath("$[0].repository.direction").value("exported"));
	}

}
