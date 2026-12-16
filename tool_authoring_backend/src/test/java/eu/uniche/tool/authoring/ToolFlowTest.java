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
 * The whole backend against stand-ins for its two platform services: {@link TestIdp} signs the
 * tokens and {@link StubCatalogue} answers as the Catalogue would for each user. The database is the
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

}
