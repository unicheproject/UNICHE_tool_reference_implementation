package eu.uniche.tool.authoring.project;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import eu.uniche.tool.authoring.platform.catalogue.CatalogueModel;

/**
 * Companion rows, in plain SQL so that the statements can be carried to any stack.
 *
 * <p>Two rules hold for every statement: writes that come from the Catalogue are idempotent upserts
 * on the project id, and reads never return a soft-deleted row.
 */
@Repository
public class ProjectRepository {

	private static final String COLUMNS = """
			id, org_id, name, slug, status, description, published,
			public_org_name, public_image_key, public_image_content_type, public_synced_at""";

	private final JdbcClient jdbc;

	ProjectRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Creates the row on first sight of a project and refreshes the copied platform fields
	 * afterwards. Tool fields are left alone. A row that was soft-deleted comes back to life, which is
	 * what a project restored in the Catalogue needs.
	 */
	public ProjectRow upsertFromCatalogue(CatalogueModel.Project project) {
		return jdbc.sql("""
				INSERT INTO project (id, org_id, name, slug, status)
				VALUES (:id, :orgId, :name, :slug, :status)
				ON CONFLICT (id) DO UPDATE
				   SET org_id = EXCLUDED.org_id, name = EXCLUDED.name, slug = EXCLUDED.slug,
				       status = EXCLUDED.status, updated_at = now(), deleted_at = NULL
				RETURNING\s""" + COLUMNS)
			.param("id", project.id())
			.param("orgId", project.orgId())
			.param("name", project.name())
			.param("slug", project.slug())
			.param("status", project.status())
			.query(ProjectRepository::row)
			.single();
	}

	/** Rows of the given projects, for merging tool fields into a list that came from the Catalogue. */
	public List<ProjectRow> findAll(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("SELECT " + COLUMNS + " FROM project WHERE id IN (:ids) AND deleted_at IS NULL")
			.param("ids", ids)
			.query(ProjectRepository::row)
			.list();
	}

	public void updateDescription(UUID id, String description) {
		jdbc.sql("UPDATE project SET description = :description, updated_at = now() WHERE id = :id")
			.param("id", id)
			.param("description", description)
			.update();
	}

	public void setPublished(UUID id, boolean published) {
		jdbc.sql("UPDATE project SET published = :published, updated_at = now() WHERE id = :id")
			.param("id", id)
			.param("published", published)
			.update();
	}

	/** Records what the anonymous experience app may show; null values clear the image. */
	public void updatePublicSnapshot(UUID id, String orgName, String imageKey, String imageContentType) {
		jdbc.sql("""
				UPDATE project
				   SET public_org_name = :orgName, public_image_key = :imageKey,
				       public_image_content_type = :imageContentType, public_synced_at = now()
				 WHERE id = :id""")
			.param("id", id)
			.param("orgName", orgName)
			.param("imageKey", imageKey)
			.param("imageContentType", imageContentType)
			.update();
	}

	/**
	 * The Catalogue no longer shows the project. The row stays, marked, and stops being public at
	 * once. Stored content is reclaimed later (docs/catalogue_integration/reconciliation.md).
	 */
	public void softDelete(UUID id) {
		jdbc.sql("UPDATE project SET deleted_at = now(), published = false WHERE id = :id AND deleted_at IS NULL")
			.param("id", id)
			.update();
	}

	/** The organisation a live row belongs to, if the tool has ever seen the project. */
	public Optional<UUID> findOrgId(UUID id) {
		return jdbc.sql("SELECT org_id FROM project WHERE id = :id AND deleted_at IS NULL")
			.param("id", id)
			.query(UUID.class)
			.optional();
	}

	/**
	 * Retires every live row of the organisation that is not among the given projects. Only safe
	 * with the complete list of the organisation's projects, which a manager's view is.
	 */
	public void softDeleteMissing(UUID orgId, Collection<UUID> liveIds) {
		String retire = "UPDATE project SET deleted_at = now(), published = false WHERE org_id = :orgId AND deleted_at IS NULL";
		if (liveIds.isEmpty()) {
			jdbc.sql(retire).param("orgId", orgId).update();
		}
		else {
			jdbc.sql(retire + " AND id NOT IN (:liveIds)").param("orgId", orgId).param("liveIds", liveIds).update();
		}
	}

	/** What the audience may see: published and not deleted. Needs no user and no Catalogue. */
	public List<ProjectRow> findPublished() {
		return jdbc
			.sql("SELECT " + COLUMNS + " FROM project WHERE published AND deleted_at IS NULL ORDER BY lower(name)")
			.query(ProjectRepository::row)
			.list();
	}

	public Optional<ProjectRow> findPublished(UUID id) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM project WHERE id = :id AND published AND deleted_at IS NULL")
			.param("id", id)
			.query(ProjectRepository::row)
			.optional();
	}

	private static ProjectRow row(ResultSet rs, int rowNumber) throws SQLException {
		Timestamp synced = rs.getTimestamp("public_synced_at");
		return new ProjectRow(rs.getObject("id", UUID.class), rs.getObject("org_id", UUID.class),
				rs.getString("name"), rs.getString("slug"), rs.getString("status"), rs.getString("description"),
				rs.getBoolean("published"), rs.getString("public_org_name"), rs.getString("public_image_key"),
				rs.getString("public_image_content_type"), synced != null ? synced.toInstant() : null);
	}

}
