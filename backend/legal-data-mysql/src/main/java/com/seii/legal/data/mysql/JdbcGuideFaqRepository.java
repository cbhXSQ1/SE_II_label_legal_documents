package com.seii.legal.data.mysql;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.GuideFaqDocument;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.GuideFaqRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcGuideFaqRepository implements GuideFaqRepository {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final RowMapper<GuideFaqDocument> FAQ = (rs, index) -> new GuideFaqDocument(
            rs.getString("faq_id"),
            rs.getString("title"),
            rs.getString("guide_version"),
            rs.getString("problem"),
            rs.getString("resolution"),
            decodeTags(rs.getString("tags")),
            rs.getString("status"),
            rs.getString("author_id"),
            rs.getString("updated_by"),
            rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public JdbcGuideFaqRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public PageResult<GuideFaqDocument> search(String keyword, String guideVersion, boolean includeDrafts, int page, int size) {
        String where = """
                guide_faq_document
                WHERE (? IS NULL OR LOCATE(?, title) > 0 OR LOCATE(?, problem) > 0
                       OR LOCATE(?, resolution) > 0 OR LOCATE(?, IFNULL(CAST(tags AS CHAR), '')) > 0)
                  AND (? IS NULL OR guide_version = ?)
                  AND (? = 1 OR status = 'PUBLISHED')
                """;
        return JdbcRows.page(jdbc, FAQ, where, "updated_at DESC, faq_id DESC", page, size,
                keyword, keyword, keyword, keyword, keyword,
                guideVersion, guideVersion,
                includeDrafts ? 1 : 0);
    }

    @Override
    public Optional<GuideFaqDocument> findById(String faqId) {
        return jdbc.query("SELECT * FROM guide_faq_document WHERE faq_id = ?", FAQ, faqId)
                .stream().findFirst();
    }

    @Override
    public String save(GuideFaqDocument document) {
        String id = JdbcRows.id(document.faqId());
        jdbc.update("""
                INSERT INTO guide_faq_document(faq_id, title, guide_version, problem, resolution, tags, status,
                                               author_id, updated_by, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id,
                document.title(),
                document.guideVersion(),
                document.problem(),
                document.resolution(),
                encodeTags(document.tags()),
                document.status(),
                document.authorId(),
                document.updatedBy(),
                document.createdAt(),
                document.updatedAt());
        return id;
    }

    @Override
    public void update(GuideFaqDocument document) {
        int updated = jdbc.update("""
                UPDATE guide_faq_document
                SET title = ?, guide_version = ?, problem = ?, resolution = ?, tags = ?, status = ?,
                    updated_by = ?, updated_at = ?
                WHERE faq_id = ?
                """,
                document.title(),
                document.guideVersion(),
                document.problem(),
                document.resolution(),
                encodeTags(document.tags()),
                document.status(),
                document.updatedBy(),
                document.updatedAt(),
                document.faqId());
        if (updated == 0) {
            throw new DataConflictException("文档不存在或已被删除");
        }
    }

    @Override
    public boolean delete(String faqId) {
        return jdbc.update("DELETE FROM guide_faq_document WHERE faq_id = ?", faqId) > 0;
    }

    private static String encodeTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return null;
        }
        try {
            return MAPPER.writeValueAsString(tags);
        } catch (Exception exception) {
            throw new IllegalArgumentException("无法序列化文档标签", exception);
        }
    }

    private static List<String> decodeTags(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            List<String> tags = MAPPER.readValue(value, new TypeReference<List<String>>() {
            });
            return tags == null ? List.of() : tags.stream()
                    .filter(item -> item != null && !item.isBlank())
                    .map(String::trim)
                    .toList();
        } catch (Exception exception) {
            return List.of();
        }
    }
}
