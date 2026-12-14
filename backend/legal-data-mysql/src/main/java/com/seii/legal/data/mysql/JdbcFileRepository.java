package com.seii.legal.data.mysql;

import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.StoredFileMeta;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.FileRepository;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcFileRepository implements FileRepository {
    private final JdbcTemplate jdbc;

    public JdbcFileRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String save(String fileName, String format, byte[] content, String uploaderId,
                       LocalDateTime time, String type) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO stored_file(file_id, file_name, file_format, content, uploader_id, uploaded_at, file_type)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, fileName, format, content, uploaderId, time, type);
        return id;
    }

    @Override
    public Optional<StoredFile> find(String fileId) {
        return jdbc.query("""
                SELECT file_id, file_name, file_format, content, uploader_id, uploaded_at, file_type
                FROM stored_file WHERE file_id = ?
                """, (rs, index) -> new StoredFile(rs.getString("file_id"), rs.getString("file_name"),
                rs.getString("file_format"), rs.getBytes("content"), rs.getString("uploader_id"),
                rs.getObject("uploaded_at", LocalDateTime.class), rs.getString("file_type"), null),
                fileId).stream().findFirst();
    }

    @Override
    public Map<String, StoredFileMeta> findMetaByIds(Collection<String> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return Map.of();
        }
        List<String> ids = fileIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        return jdbc.query("""
                SELECT file_id, file_name, file_format FROM stored_file
                WHERE file_id IN (""" + placeholders + """
                )
                """, (rs, index) -> new StoredFileMeta(
                        rs.getString("file_id"), rs.getString("file_name"), rs.getString("file_format")),
                ids.toArray()).stream()
                .collect(java.util.stream.Collectors.toMap(
                        StoredFileMeta::fileId, meta -> meta, (left, right) -> left));
    }

    @Override
    public void delete(String fileId) {
        try {
            jdbc.update("DELETE FROM stored_file WHERE file_id = ?", fileId);
        } catch (DataIntegrityViolationException referenced) {
            throw new DataConflictException("文件仍被引用");
        }
    }
}
