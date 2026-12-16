package eu.uniche.tool.authoring.asset;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Asset metadata. Every query names the project, so an asset id alone never reaches a file. */
@Repository
public class AssetRepository {

	private static final String COLUMNS = "id, project_id, storage_key, original_filename, content_type, size_bytes, created_by, created_at";

	private final JdbcClient jdbc;

	AssetRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(AssetRow asset) {
		jdbc.sql("""
				INSERT INTO project_asset (id, project_id, storage_key, original_filename, content_type, size_bytes, created_by)
				VALUES (:id, :projectId, :storageKey, :filename, :contentType, :size, :createdBy)""")
			.param("id", asset.id())
			.param("projectId", asset.projectId())
			.param("storageKey", asset.storageKey())
			.param("filename", asset.originalFilename())
			.param("contentType", asset.contentType())
			.param("size", asset.sizeBytes())
			.param("createdBy", asset.createdBy())
			.update();
	}

	public List<AssetRow> findByProject(UUID projectId) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM project_asset WHERE project_id = :projectId ORDER BY created_at, id")
			.param("projectId", projectId)
			.query(AssetRepository::row)
			.list();
	}

	public Optional<AssetRow> find(UUID projectId, UUID assetId) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM project_asset WHERE project_id = :projectId AND id = :id")
			.param("projectId", projectId)
			.param("id", assetId)
			.query(AssetRepository::row)
			.optional();
	}

	public int count(UUID projectId) {
		return jdbc.sql("SELECT count(*) FROM project_asset WHERE project_id = :projectId")
			.param("projectId", projectId)
			.query(Integer.class)
			.single();
	}

	public void delete(UUID projectId, UUID assetId) {
		jdbc.sql("DELETE FROM project_asset WHERE project_id = :projectId AND id = :id")
			.param("projectId", projectId)
			.param("id", assetId)
			.update();
	}

	private static AssetRow row(ResultSet rs, int rowNumber) throws SQLException {
		return new AssetRow(rs.getObject("id", UUID.class), rs.getObject("project_id", UUID.class),
				rs.getString("storage_key"), rs.getString("original_filename"), rs.getString("content_type"),
				rs.getLong("size_bytes"), rs.getString("created_by"), rs.getTimestamp("created_at").toInstant());
	}

}
