package eu.uniche.tool.authoring.platform.catalogue;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.Authorization;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.Image;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.Organisation;
import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel.Project;

/**
 * Everything this tool asks of the UNICHE Catalogue, and nothing more. It is the only door to the
 * Catalogue: no other class knows its URL.
 *
 * <p>The contract every implementation keeps, in any language:
 *
 * <ul>
 * <li>Each call is made <b>as the signed-in user</b>, by forwarding that user's bearer token. The
 * Catalogue therefore authorizes the real user, and the tool cannot grant more than the user has.
 * <li>A refusal is reported as a {@link CatalogueException} carrying the Catalogue's status: 401
 * (token not accepted), 403 (known user, not allowed), 404 (no access, or it does not exist).
 * <li>When the Catalogue cannot be reached or answers with a server error, the call fails with 503.
 * It never returns something that could be read as "allowed".
 * </ul>
 */
public interface CatalogueClient {

	/** What the caller manages and is a curator of. */
	Authorization authorization();

	/** Organisations the caller can reach: all for a platform admin, otherwise managed or member. */
	List<Organisation> organisations();

	/** One organisation; 404 when the caller has no relationship to it. */
	Organisation organisation(UUID orgId);

	/** The organisation's branding image, or empty when it has none. */
	Optional<Image> organisationImage(UUID orgId);

	/** Projects of the organisation the caller can see, of every tool. */
	List<Project> projects(UUID orgId);

	/** One project. Succeeding <b>is</b> the access check; 404 means no access or gone. */
	Project project(UUID projectId);

	/** Creates a project for {@code toolSlug}. Managers of the organisation and admins only. */
	Project createProject(UUID orgId, String name, String slug, String toolSlug);

	/** Changes the name. Managers of the organisation and admins only. */
	Project renameProject(UUID projectId, String name);

	/** The project's branding image, or empty when it has none. */
	Optional<Image> projectImage(UUID projectId);

	/** Sets or replaces the branding image. Managers of the organisation and admins only. */
	Project setProjectImage(UUID projectId, String filename, String contentType, byte[] bytes);

	/** Removes the branding image. Managers of the organisation and admins only. */
	void removeProjectImage(UUID projectId);

}
