package com.seii.legal.data.mysql;

import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.ReadingRecord;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.GuideRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcGuideRepository implements GuideRepository {
    private static final String SELECT_VERSION = """
            SELECT version, scope, imported_at, operator_id, status, tags, relation_types, diagram_rules, file_id
            FROM guide_version
            """;
    private static final RowMapper<GuideVersion> VERSION_ROW = (rs, index) -> new GuideVersion(
            rs.getString("version"), rs.getString("scope"), rs.getObject("imported_at", LocalDateTime.class),
            rs.getString("operator_id"), rs.getString("status"), JsonLists.decode(rs.getString("tags"), JsonLists.STRINGS),
            JsonLists.decode(rs.getString("relation_types"), JsonLists.STRINGS), rs.getString("diagram_rules"), rs.getString("file_id"));

    private final JdbcTemplate jdbc;

    public JdbcGuideRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<GuideVersion> findVersion(String version) {
        return jdbc.query(SELECT_VERSION + "WHERE version = ?", VERSION_ROW, version).stream().findFirst();
    }

    @Override
    public List<GuideVersion> findAvailable() {
        return jdbc.query(SELECT_VERSION
                + "WHERE status IN ('ACTIVE', 'AVAILABLE') ORDER BY imported_at DESC, version", VERSION_ROW);
    }

    @Override
    public String saveVersion(GuideVersion version) {
        String fileId = version.fileId();
        try {
            jdbc.update("""
                    INSERT INTO guide_version(version, scope, imported_at, operator_id, status, tags,
                                              relation_types, diagram_rules, file_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, version.version(), version.scope(), version.importedAt(), version.operatorId(),
                    version.status(), JsonLists.encode(version.tags()), JsonLists.encode(version.relationTypes()), version.diagramRules(),
                    fileId == null || fileId.isBlank() ? null : fileId);
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("版本号已存在");
        }
        return version.version();
    }

    @Override
    public void saveReference(String objectType, String objectId, String version) {
        jdbc.update("""
                INSERT INTO guide_reference(object_type, object_id, version) VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE version = ?
                """, objectType, objectId, version, version);
    }

    @Override
    public Optional<String> findReference(String objectType, String objectId) {
        return jdbc.query("SELECT version FROM guide_reference WHERE object_type = ? AND object_id = ?",
                (rs, index) -> rs.getString("version"), objectType, objectId).stream().findFirst();
    }

    @Override
    public void saveReadingRecord(ReadingRecord record) {
        jdbc.update("""
                INSERT INTO guide_reading(user_id, version, read_at) VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE read_at = GREATEST(read_at, ?)
                """, record.userId(), record.version(), record.readAt(), record.readAt());
    }

    @Override
    public Optional<ReadingRecord> findReadingRecord(String userId, String version) {
        return jdbc.query("""
                SELECT user_id, version, read_at FROM guide_reading WHERE user_id = ? AND version = ?
                """, (rs, index) -> new ReadingRecord(rs.getString("user_id"), rs.getString("version"),
                rs.getObject("read_at", LocalDateTime.class)), userId, version).stream().findFirst();
    }
}
