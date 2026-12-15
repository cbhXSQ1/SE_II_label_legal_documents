package com.seii.legal.data.mysql;

import com.seii.legal.data.entity.GuideDocument;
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
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcGuideRepository implements GuideRepository {
    private static final String SELECT_VERSION = """
            SELECT version, scope, imported_at, operator_id, status, non_proposition_types,
                   proposition_types, relation_types, diagram_rules, file_id
            FROM guide_version
            """;
    private static final RowMapper<GuideVersion> VERSION_ROW = (rs, index) -> new GuideVersion(
            rs.getString("version"), rs.getString("scope"), rs.getObject("imported_at", LocalDateTime.class),
            rs.getString("operator_id"), rs.getString("status"),
            GuideJson.decodeTypes(rs.getString("non_proposition_types")),
            GuideJson.decodeTypes(rs.getString("proposition_types")),
            GuideJson.decodeRelations(rs.getString("relation_types")),
            GuideJson.decodeRules(rs.getString("diagram_rules")), rs.getString("file_id"));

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
    public List<GuideVersion> findAll() {
        return jdbc.query(SELECT_VERSION + "ORDER BY imported_at DESC, version", VERSION_ROW);
    }

    @Override
    public String saveVersion(GuideVersion version) {
        String fileId = version.fileId();
        try {
            jdbc.update("""
                    INSERT INTO guide_version(version, scope, imported_at, operator_id, status,
                                              non_proposition_types, proposition_types, relation_types,
                                              diagram_rules, file_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, version.version(), version.scope(), version.importedAt(), version.operatorId(),
                    version.status(), GuideJson.encode(version.nonPropositionTypes()),
                    GuideJson.encode(version.propositionTypes()), GuideJson.encode(version.relationTypes()),
                    GuideJson.encode(version.diagramRules()), fileId == null || fileId.isBlank() ? null : fileId);
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("版本号已存在");
        }
        return version.version();
    }

    @Override
    public int countReferences(String version) {
        Integer count = jdbc.queryForObject("""
                SELECT
                    (SELECT COUNT(*) FROM annotation_task WHERE guide_version = ?) +
                    (SELECT COUNT(*) FROM learning_material WHERE guide_version = ?) +
                    (SELECT COUNT(*) FROM exercise WHERE guide_version = ?) +
                    (SELECT COUNT(*) FROM teaching_question_version WHERE guide_version = ?) +
                    (SELECT COUNT(*) FROM guide_faq_document WHERE guide_version = ?)
                """, Integer.class, version, version, version, version, version);
        return count == null ? 0 : count;
    }

    /**
     * 删除未被业务对象引用的指南版本。
     *
     * <p>{@code guide_reference} 与 {@code guide_reading} 是版本自身的附属元数据，
     * 对 {@code guide_version} 有 RESTRICT 外键。它们不是“任务/材料/练习/题目”引用，
     * 删除版本时一并清理，避免外键把可删除的误导入版本挡住。</p>
     */
    @Override
    @Transactional
    public void deleteVersion(String version) {
        jdbc.update("DELETE FROM guide_reading WHERE version = ?", version);
        jdbc.update("DELETE FROM guide_reference WHERE version = ?", version);
        try {
            int deleted = jdbc.update("DELETE FROM guide_version WHERE version = ?", version);
            if (deleted == 0) {
                throw new DataConflictException("指南版本不存在或已被删除");
            }
        } catch (org.springframework.dao.DataIntegrityViolationException conflict) {
            throw new DataConflictException("指南版本仍被引用，无法删除");
        }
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
                INSERT INTO guide_reading(user_id, version, read_at, confirmed_at, confirmed)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    read_at = GREATEST(read_at, VALUES(read_at)),
                    confirmed_at = GREATEST(COALESCE(confirmed_at, VALUES(confirmed_at)),
                                            COALESCE(VALUES(confirmed_at), confirmed_at)),
                    confirmed = confirmed OR VALUES(confirmed)
                """, record.userId(), record.version(), record.readAt(), record.confirmedAt(), record.confirmed());
    }

    @Override
    public Optional<ReadingRecord> findReadingRecord(String userId, String version) {
        return jdbc.query("""
                SELECT user_id, version, read_at, confirmed_at, confirmed
                FROM guide_reading WHERE user_id = ? AND version = ?
                """, (rs, index) -> new ReadingRecord(rs.getString("user_id"), rs.getString("version"),
                rs.getObject("read_at", LocalDateTime.class),
                rs.getObject("confirmed_at", LocalDateTime.class), rs.getBoolean("confirmed")),
                userId, version).stream().findFirst();
    }

    @Override
    public Optional<GuideDocument> findDocument(String version) {
        return jdbc.query("""
                SELECT version, file_name, format, html_content, updated_at
                FROM guide_document WHERE version = ?
                """,
                (rs, index) -> new GuideDocument(
                        rs.getString("version"),
                        rs.getString("file_name"),
                        rs.getString("format"),
                        rs.getString("html_content"),
                        rs.getObject("updated_at", LocalDateTime.class)),
                version).stream().findFirst();
    }

    @Override
    public void saveDocument(GuideDocument document) {
        jdbc.update("""
                INSERT INTO guide_document(version, file_name, format, html_content, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    file_name = VALUES(file_name),
                    format = VALUES(format),
                    html_content = VALUES(html_content),
                    updated_at = VALUES(updated_at)
                """,
                document.version(),
                document.fileName(),
                document.format(),
                document.htmlContent(),
                document.updatedAt());
    }
}
