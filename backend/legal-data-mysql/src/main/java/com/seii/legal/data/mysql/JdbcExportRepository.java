package com.seii.legal.data.mysql;

import com.seii.legal.data.entity.ExportFile;
import com.seii.legal.data.entity.ExportRecord;
import com.seii.legal.data.entity.ImportPreviewRecord;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.ExportRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcExportRepository implements ExportRepository {
    private final JdbcTemplate jdbc;

    public JdbcExportRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<ExportRecord> EXPORT_RECORD = (rs, index) -> new ExportRecord(
            rs.getString("export_id"), rs.getString("exporter_id"),
            rs.getObject("exported_at", LocalDateTime.class), rs.getString("task_id"),
            rs.getString("guide_version"), rs.getString("file_name"), rs.getString("format"),
            rs.getString("content_type"), rs.getString("data_format"), rs.getString("diagram_format"),
            rs.getString("file_id"));

    private static final RowMapper<ImportPreviewRecord> IMPORT_PREVIEW_RECORD = (rs, index) -> new ImportPreviewRecord(
            rs.getString("import_id"), rs.getString("task_id"), rs.getString("source_file_id"),
            rs.getString("guide_version"), rs.getString("preview_json"),
            rs.getObject("created_at", LocalDateTime.class));

    @Override
    public String saveRecord(ExportRecord record, String requestId) {
        if (requestId == null || requestId.isBlank()) throw new IllegalArgumentException("导出请求标识不能为空");
        String id = JdbcRows.id(record.exportId());
        try {
            jdbc.update("""
                INSERT INTO export_record (export_id, exporter_id, exported_at, task_id, guide_version, file_name, format,
                                           content_type, data_format, diagram_format, file_id, request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                    id,
                    record.exporterId(),
                    record.exportedAt(),
                    record.taskId(),
                    record.guideVersion(),
                    record.fileName(),
                    record.format(),
                    record.contentType(),
                    record.dataFormat(),
                    record.diagramFormat(),
                    record.fileId(),
                    requestId);
            return id;
        } catch (DuplicateKeyException duplicate) {
            return jdbc.queryForList("SELECT export_id FROM export_record WHERE exporter_id=? AND request_id=? FOR SHARE",
                    String.class, record.exporterId(), requestId).stream().findFirst()
                    .orElseThrow(() -> new DataConflictException("导出标识重复"));
        }
    }

    @Transactional
    @Override
    public String saveFile(ExportFile file, String exportId) {
        var owner = jdbc.queryForMap("SELECT exporter_id, file_id FROM export_record WHERE export_id=? FOR UPDATE", exportId);
        String existing = (String) owner.get("file_id");
        if (existing != null) return existing;

        String id = JdbcRows.id(file.fileId());
        jdbc.update("""
                INSERT INTO stored_file(file_id,file_name,file_format,content,uploader_id,uploaded_at,file_type)
                VALUES (?,?,?,?,?,?,'EXPORT')
                """, id, file.fileName(), file.format(), file.content(), owner.get("exporter_id"), file.savedAt());
        jdbc.update("UPDATE export_record SET file_id=? WHERE export_id=?", id, exportId);
        return id;
    }

    @Override
    public List<ExportRecord> findRecords(String taskId) {
        return jdbc.query("SELECT * FROM export_record WHERE task_id=? ORDER BY exported_at DESC, export_id", EXPORT_RECORD, taskId);
    }

    @Override
    @Transactional
    public String saveImportPreview(ImportPreviewRecord preview) {
        String id = JdbcRows.id(preview.importId());
        try {
            jdbc.update("""
                    INSERT INTO import_preview(import_id, task_id, source_file_id, guide_version, preview_json, created_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, id, preview.taskId(), preview.sourceFileId(), preview.guideVersion(),
                    preview.previewJson(), preview.createdAt());
        } catch (DuplicateKeyException duplicate) {
            try {
                int updated = jdbc.update("""
                        UPDATE import_preview SET import_id=?, source_file_id=?, guide_version=?, preview_json=?, created_at=?
                        WHERE task_id=?
                        """, id, preview.sourceFileId(), preview.guideVersion(), preview.previewJson(),
                        preview.createdAt(), preview.taskId());
                if (updated == 0) throw new DataConflictException("导入标识已属于其他任务");
            } catch (DuplicateKeyException idConflict) {
                throw new DataConflictException("导入标识已属于其他任务");
            }
        }
        return id;
    }

    @Override
    public Optional<ImportPreviewRecord> findImportPreview(String taskId) {
        return jdbc.query("SELECT * FROM import_preview WHERE task_id=?", IMPORT_PREVIEW_RECORD, taskId).stream().findFirst();
    }

    @Override
    public void deleteImportPreview(String taskId) {
        jdbc.update("DELETE FROM import_preview WHERE task_id=?", taskId);
    }

    @Override
    public boolean importFingerprintExists(String fingerprint) {
        if (fingerprint == null || fingerprint.isBlank()) {
            return false;
        }
        return !jdbc.queryForList("SELECT fingerprint FROM import_fingerprint WHERE fingerprint=?",
                String.class, fingerprint.trim()).isEmpty();
    }

    @Override
    public boolean claimImportFingerprint(
            String fingerprint, String importerId, String sourceFileId, LocalDateTime time) {
        if (fingerprint == null || fingerprint.isBlank()) {
            throw new IllegalArgumentException("导入指纹不能为空");
        }
        try {
            jdbc.update("""
                    INSERT INTO import_fingerprint(fingerprint, task_id, imported_by, source_file_id, imported_at)
                    VALUES (?, NULL, ?, ?, ?)
                    """, fingerprint.trim(), importerId, sourceFileId, time);
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    @Override
    public void bindImportFingerprint(String fingerprint, String taskId) {
        int changed = jdbc.update("UPDATE import_fingerprint SET task_id=? WHERE fingerprint=?",
                taskId, fingerprint == null ? null : fingerprint.trim());
        if (changed != 1) {
            throw new DataConflictException("导入指纹不存在");
        }
    }
}
