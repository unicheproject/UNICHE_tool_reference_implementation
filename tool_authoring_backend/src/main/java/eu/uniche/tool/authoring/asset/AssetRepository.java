package eu.uniche.tool.authoring.asset;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import eu.uniche.tool.authoring.asset.AssetRow.Attribution;
import eu.uniche.tool.authoring.asset.AssetRow.ExportRequest;
import eu.uniche.tool.authoring.asset.AssetRow.RepositoryLink;
import eu.uniche.tool.authoring.asset.AssetRow.Thumbnail;

/** Asset metadata. Every query names the project, so an asset id alone never reaches a file. */
@Repository
public class AssetRepository {

	private static final String COLUMNS = """
			id, project_id, kind, storage_key, original_filename, content_type, size_bytes, created_by, created_at,
			thumbnail_storage_key, thumbnail_content_type, thumbnail_size_bytes,
			repository_asset_id, repository_version_id, repository_file_id, repository_sha256, repository_link,
			repository_linked_at, repository_linked_by, export_idempotency_key, export_request,
			source, source_title, source_creators, source_license, source_url""";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final JdbcClient jdbc;

	AssetRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Inserts the asset with its thumbnail and, for an imported one, its link. */
	public void insert(AssetRow asset) {
		Thumbnail thumbnail = asset.thumbnail();
		jdbc.sql("""
				INSERT INTO project_asset (id, project_id, kind, storage_key, original_filename, content_type,
					size_bytes, created_by, thumbnail_storage_key, thumbnail_content_type, thumbnail_size_bytes)
				VALUES (:id, :projectId, :kind, :storageKey, :filename, :contentType, :size, :createdBy,
					:thumbnailKey, :thumbnailType, :thumbnailSize)""")
			.param("id", asset.id())
			.param("projectId", asset.projectId())
			.param("kind", asset.kind())
			.param("storageKey", asset.storageKey())
			.param("filename", asset.originalFilename())
			.param("contentType", asset.contentType())
			.param("size", asset.sizeBytes())
			.param("createdBy", asset.createdBy())
			.param("thumbnailKey", thumbnail == null ? null : thumbnail.storageKey())
			.param("thumbnailType", thumbnail == null ? null : thumbnail.contentType())
			.param("thumbnailSize", thumbnail == null ? null : thumbnail.sizeBytes())
			.update();
		if (asset.link() != null) {
			link(asset.projectId(), asset.id(), asset.link());
		}
	}

	/** Records where the asset came from or went to. Text is cut to what the columns hold. */
	public void link(UUID projectId, UUID assetId, RepositoryLink link) {
		Attribution attribution = link.attribution();
		jdbc.sql("""
				UPDATE project_asset
				SET repository_asset_id = :assetId, repository_version_id = :versionId, repository_file_id = :fileId,
					repository_sha256 = :sha256, repository_link = :direction, repository_linked_at = :linkedAt,
					repository_linked_by = :linkedBy, source = :source, source_title = :title,
					source_creators = :creators, source_license = :license, source_url = :url
				WHERE project_id = :projectId AND id = :id""")
			.param("assetId", link.assetId())
			.param("versionId", link.versionId())
			.param("fileId", link.fileId())
			.param("sha256", link.sha256())
			.param("direction", link.direction())
			.param("linkedAt", Timestamp.from(link.linkedAt()))
			.param("linkedBy", link.linkedBy())
			.param("source", cut(attribution.source(), 32))
			.param("title", cut(attribution.title(), 500))
			.param("creators", cut(attribution.creators(), 1000))
			.param("license", cut(attribution.license(), 500))
			.param("url", cut(attribution.url(), 1000))
			.param("projectId", projectId)
			.param("id", assetId)
			.update();
	}

	/**
	 * Starts an export: saves its idempotency key and request, before the Repository is asked. Only
	 * one can start: the row must have no key and no link yet, checked in the same statement, so two
	 * requests at the same moment cannot each save a key of their own (and create two assets).
	 *
	 * @return whether this call started it; if not, read the row again for the key that won
	 */
	public boolean startExport(UUID projectId, UUID assetId, UUID key, ExportRequest request) {
		return jdbc.sql("""
				UPDATE project_asset SET export_idempotency_key = :key, export_request = CAST(:request AS jsonb)
				WHERE project_id = :projectId AND id = :id
					AND export_idempotency_key IS NULL AND repository_asset_id IS NULL""")
			.param("key", key)
			.param("request", toJson(request))
			.param("projectId", projectId)
			.param("id", assetId)
			.update() == 1;
	}

	/**
	 * Records the request of an export that was started before requests were saved, so that from
	 * now on it is resumed with this one. Only if none is recorded yet.
	 */
	public void recordLegacyExportRequest(UUID projectId, UUID assetId, UUID key, ExportRequest request) {
		jdbc.sql("""
				UPDATE project_asset SET export_request = CAST(:request AS jsonb)
				WHERE project_id = :projectId AND id = :id AND export_idempotency_key = :key AND export_request IS NULL""")
			.param("request", toJson(request))
			.param("projectId", projectId)
			.param("id", assetId)
			.param("key", key)
			.update();
	}

	/**
	 * Forgets an export that the Repository refused outright on its first attempt, so that the user
	 * can correct the values and start again. Only that key, and only while nothing is linked.
	 */
	public void abandonExport(UUID projectId, UUID assetId, UUID key) {
		jdbc.sql("""
				UPDATE project_asset SET export_idempotency_key = NULL, export_request = NULL
				WHERE project_id = :projectId AND id = :id AND export_idempotency_key = :key
					AND repository_asset_id IS NULL""")
			.param("projectId", projectId)
			.param("id", assetId)
			.param("key", key)
			.update();
	}

	private static String toJson(ExportRequest request) {
		ObjectNode json = JSON.createObjectNode();
		json.set("metadata", request.metadata());
		json.put("visibility", request.visibility());
		json.put("startedAt", request.startedAt().toString());
		return json.toString();
	}

	private static ExportRequest exportRequest(String json) {
		if (json == null) {
			return null;
		}
		JsonNode node = JSON.readTree(json);
		return new ExportRequest(node.path("metadata"), node.path("visibility").asString("private"),
				java.time.Instant.parse(node.path("startedAt").asString()));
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

	/** Which of these Repository assets the project already holds a copy of. */
	public Set<String> linkedAmong(UUID projectId, Collection<String> repositoryAssetIds) {
		if (repositoryAssetIds.isEmpty()) {
			return Set.of();
		}
		return jdbc.sql("""
				SELECT repository_asset_id FROM project_asset
				WHERE project_id = :projectId AND repository_asset_id IN (:ids)""")
			.param("projectId", projectId)
			.param("ids", repositoryAssetIds)
			.query(String.class)
			.set();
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

	private static String cut(String text, int length) {
		return text == null || text.length() <= length ? text : text.substring(0, length);
	}

	private static AssetRow row(ResultSet rs, int rowNumber) throws SQLException {
		Thumbnail thumbnail = rs.getString("thumbnail_storage_key") == null ? null
				: new Thumbnail(rs.getString("thumbnail_storage_key"), rs.getString("thumbnail_content_type"),
						rs.getLong("thumbnail_size_bytes"));
		RepositoryLink link = rs.getString("repository_asset_id") == null ? null
				: new RepositoryLink(rs.getString("repository_asset_id"), rs.getString("repository_version_id"),
						rs.getString("repository_file_id"), rs.getString("repository_sha256"),
						rs.getString("repository_link"), rs.getTimestamp("repository_linked_at").toInstant(),
						rs.getString("repository_linked_by"),
						new Attribution(rs.getString("source"), rs.getString("source_title"),
								rs.getString("source_creators"), rs.getString("source_license"),
								rs.getString("source_url")));
		return new AssetRow(rs.getObject("id", UUID.class), rs.getObject("project_id", UUID.class), rs.getString("kind"),
				rs.getString("storage_key"), rs.getString("original_filename"), rs.getString("content_type"),
				rs.getLong("size_bytes"), rs.getString("created_by"), rs.getTimestamp("created_at").toInstant(),
				thumbnail, link, rs.getObject("export_idempotency_key", UUID.class),
				exportRequest(rs.getString("export_request")));
	}

}
