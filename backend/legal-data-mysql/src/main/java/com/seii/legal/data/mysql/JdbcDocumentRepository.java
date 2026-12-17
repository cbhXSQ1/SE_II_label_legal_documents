package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.DuplicateDocumentException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcDocumentRepository implements DocumentRepository {

    private static final RowMapper<Document> DOCUMENT = (rs, index) -> new Document(
            rs.getString("document_id"), rs.getString("title"), rs.getString("case_no"),
            rs.getString("document_type"), rs.getString("content"), rs.getString("file_id"),
            rs.getString("uploader_id"), rs.getObject("uploaded_at", LocalDateTime.class),
            rs.getString("scope"), SystemType.valueOf(rs.getString("source_system")),
            rs.getString("reason_text"), rs.getString("annotation_range"));

    // Filled-by/filled-at reuse document_case.operator_id/updated_at, which already carry those semantics.
    private static final RowMapper<CaseInfo> CASE_INFO = (rs, index) -> new CaseInfo(
            rs.getString("document_id"), rs.getString("case_no"), rs.getString("court"),
            rs.getString("court_level"), rs.getString("trial"), rs.getString("judgment_date"),
            rs.getString("nature"), rs.getString("cause"), rs.getString("result_type"),
            rs.getString("case_type"), rs.getString("case_name"), rs.getString("publish_date"),
            rs.getString("storage_no"), rs.getString("related_laws"), rs.getString("judge_points"),
            rs.getString("judge_gist"), rs.getBoolean("auto_parsed"), rs.getBoolean("manual_edited"),
            rs.getString("operator_id"), rs.getObject("updated_at", LocalDateTime.class));

    private static final RowMapper<AnnotationTask> ANNOTATION_TASK = (rs, index) -> new AnnotationTask(
            rs.getString("task_id"), SystemType.valueOf(rs.getString("source_system")),
            rs.getString("name"), rs.getString("description"),
            rs.getObject("deadline", LocalDateTime.class), rs.getString("guide_version"),
            rs.getString("document_id"),
            JsonLists.decode(rs.getString("annotator_ids"), JsonLists.STRINGS),
            rs.getString("arbiter_id"), TaskStatus.valueOf(rs.getString("status")),
            rs.getBoolean("draft_allowed"), rs.getString("publisher_id"),
            rs.getObject("published_at", LocalDateTime.class), rs.getString("withdraw_reason"),
            TaskWorkflowJson.decode(rs.getString("workflow")),
            rs.getString("final_reviewer_id"));

    private final JdbcTemplate jdbc;

    public JdbcDocumentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String save(Document document) {
        String caseNo = document.caseNo() == null || document.caseNo().isBlank() ? null : document.caseNo().strip();
        try {
            String id = JdbcRows.id(document.documentId());
            jdbc.update("""
                    INSERT INTO legal_document
                        (document_id, title, case_no, document_type, content, file_id, uploader_id, uploaded_at,
                         scope, source_system, reason_text, annotation_range)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, document.title(), caseNo, document.documentType(), document.content(), document.fileId(),
                    document.uploaderId(), document.uploadedAt(), document.scope(),
                    document.sourceSystem() == null ? null : document.sourceSystem().name(),
                    document.reasonText(), document.annotationRange());
            return id;
        } catch (DuplicateKeyException duplicate) {
            var existing = jdbc.query("""
                    SELECT * FROM legal_document WHERE case_no=? OR (? IS NULL AND case_no IS NULL AND title=?)
                    LIMIT 1 FOR SHARE
                    """, DOCUMENT, caseNo, caseNo, document.title()).stream().findFirst();
            if (existing.isPresent()) throw new DuplicateDocumentException(existing.get());
            throw new DataConflictException("文书标识已存在");
        }
    }

    @Override
    public Optional<Document> findById(String documentId) {
        return jdbc.query("SELECT * FROM legal_document WHERE document_id=?",
                DOCUMENT, documentId).stream().findFirst();
    }

    @Override
    public Optional<Document> findByCaseNo(String caseNo) {
        return jdbc.query("SELECT * FROM legal_document WHERE case_no=?",
                DOCUMENT, caseNo == null ? null : caseNo.strip()).stream().findFirst();
    }

    @Override
    public Optional<Document> findByFileId(String fileId) {
        if (fileId == null || fileId.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query("SELECT * FROM legal_document WHERE file_id=?",
                DOCUMENT, fileId).stream().findFirst();
    }

    @Override
    public PageResult<Document> search(String keyword, SystemType system, int page, int size) {
        String query = keyword == null ? "" : keyword;
        String source = system == null ? null : system.name();
        return JdbcRows.page(jdbc, DOCUMENT, """
                legal_document WHERE (? IS NULL OR source_system=?) AND
                    (INSTR(title,?)>0 OR INSTR(case_no,?)>0) AND
                    NOT EXISTS (SELECT 1 FROM document_archive a
                                WHERE a.document_id = legal_document.document_id)
                """, "uploaded_at DESC, document_id", page, size, source, source, query, query);
    }

    @Override
    public PageResult<Document> searchVisible(
            String keyword,
            SystemType system,
            String accountId,
            boolean includeOwnTasks,
            boolean includeOwnClasses,
            int page,
            int size) {
        String query = keyword == null ? "" : keyword;
        String source = system == null ? null : system.name();
        int ownTasks = includeOwnTasks ? 1 : 0;
        int ownClasses = includeOwnClasses ? 1 : 0;
        return JdbcRows.page(jdbc, DOCUMENT, """
                legal_document WHERE (? IS NULL OR source_system=?) AND
                    (INSTR(title,?)>0 OR INSTR(case_no,?)>0) AND
                    NOT EXISTS (SELECT 1 FROM document_archive a
                                WHERE a.document_id = legal_document.document_id) AND
                    (uploader_id = ?
                     OR (? = 1 AND EXISTS (SELECT 1 FROM annotation_task t
                            WHERE t.publisher_id = ?
                              AND t.document_id = legal_document.document_id))
                     OR (? = 1 AND EXISTS (SELECT 1 FROM teaching_question_current q
                            JOIN teaching_class c ON c.class_id = q.class_id
                            WHERE q.document_id = legal_document.document_id
                              AND c.teacher_id = ?)))
                """, "uploaded_at DESC, document_id", page, size,
                source, source, query, query,
                accountId, ownTasks, accountId, ownClasses, accountId);
    }

    @Override
    public boolean isTeachingDocumentVisibleTo(String documentId, String teacherId) {
        Boolean visible = jdbc.queryForObject("""
                SELECT EXISTS(
                    SELECT 1 FROM teaching_question_current q
                    JOIN teaching_class c ON c.class_id = q.class_id
                    WHERE q.document_id = ? AND c.teacher_id = ?
                )
                """, Boolean.class, documentId, teacherId);
        return Boolean.TRUE.equals(visible);
    }

    @Override
    @Transactional
    public void saveCaseInfo(String documentId, CaseInfo caseInfo, boolean autoParsed, boolean manualEdited, String operatorId, LocalDateTime time) {
        String caseNo = caseInfo.caseNo() == null || caseInfo.caseNo().isBlank() ? null : caseInfo.caseNo().strip();
        try {
            jdbc.update("UPDATE legal_document SET case_no=? WHERE document_id=?", caseNo, documentId);
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("案号或案例名称已经存在");
        }
        String filledBy = caseInfo.filledBy() == null ? operatorId : caseInfo.filledBy();
        LocalDateTime filledAt = caseInfo.filledAt() == null ? time : caseInfo.filledAt();
        jdbc.update("""
                INSERT INTO document_case
                    (case_no, case_name, court, court_level, trial, judgment_date, nature, cause,
                     result_type, case_type, publish_date, storage_no, related_laws, judge_points,
                     judge_gist, document_id, auto_parsed, manual_edited, operator_id, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE case_no=VALUES(case_no),
                    case_name=VALUES(case_name),
                    court=VALUES(court),
                    court_level=VALUES(court_level),
                    trial=VALUES(trial),
                    judgment_date=VALUES(judgment_date),
                    nature=VALUES(nature),
                    cause=VALUES(cause),
                    result_type=VALUES(result_type),
                    case_type=VALUES(case_type),
                    publish_date=VALUES(publish_date),
                    storage_no=VALUES(storage_no),
                    related_laws=VALUES(related_laws),
                    judge_points=VALUES(judge_points),
                    judge_gist=VALUES(judge_gist),
                    auto_parsed=VALUES(auto_parsed),
                    manual_edited=VALUES(manual_edited),
                    operator_id=VALUES(operator_id),
                    updated_at=VALUES(updated_at)
                """,
                caseNo, caseInfo.caseName(), caseInfo.court(), caseInfo.level(), caseInfo.trial(), caseInfo.date(),
                caseInfo.nature(), caseInfo.cause(), caseInfo.resultType(), caseInfo.caseType(),
                caseInfo.publishDate(), caseInfo.storageNo(), caseInfo.relatedLaws(), caseInfo.judgePoints(),
                caseInfo.judgeGist(), documentId, autoParsed, manualEdited, filledBy, filledAt);
    }

    @Override
    public Optional<CaseInfo> findCaseInfo(String documentId) {
        return jdbc.query("SELECT * FROM document_case WHERE document_id=?",
                CASE_INFO, documentId).stream().findFirst();
    }

    @Override
    @Transactional
    public void saveRangeChange(String documentId, String beforeRange, String afterRange, String operatorId, LocalDateTime time) {
        int changed = jdbc.update("UPDATE legal_document SET scope=? WHERE document_id=? AND scope <=> ?",
                afterRange, documentId, beforeRange);
        if (changed == 0) throw new DataConflictException("文书不存在或标注范围已经变更");
        jdbc.update("""
                INSERT INTO document_range_log(document_id,before_range,after_range,operator_id,changed_at)
                VALUES (?,?,?,?,?)
                """, documentId, beforeRange, afterRange, operatorId, time);
    }

    @Override
    public void updateReasonText(String documentId, String reasonText) {
        int changed = jdbc.update("UPDATE legal_document SET reason_text=? WHERE document_id=?",
                reasonText, documentId);
        if (changed == 0) throw new DataConflictException("文书不存在");
    }

    @Override
    public boolean isReferenced(String documentId) {
        Boolean referenced = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM task_round WHERE document_id = ?)
                    OR EXISTS(SELECT 1 FROM annotation_task
                              WHERE document_id = ?)
                """, Boolean.class, documentId, documentId);
        return Boolean.TRUE.equals(referenced);
    }

    @Override
    public boolean isArchived(String documentId) {
        Boolean archived = jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM document_archive WHERE document_id = ?)",
                Boolean.class, documentId);
        return Boolean.TRUE.equals(archived);
    }

    @Override
    @Transactional
    public void archive(String documentId, String operatorId, String reason, LocalDateTime time) {
        jdbc.update("""
                INSERT INTO document_archive(document_id, archived_by, archived_at, reason)
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE archived_by = VALUES(archived_by),
                    archived_at = VALUES(archived_at), reason = VALUES(reason)
                """, documentId, operatorId, time, reason);
    }

    @Override
    @Transactional
    public void delete(String documentId) {
        jdbc.update("DELETE FROM document_range_log WHERE document_id = ?", documentId);
        jdbc.update("DELETE FROM document_case WHERE document_id = ?", documentId);
        jdbc.update("DELETE FROM legal_document WHERE document_id = ?", documentId);
    }

    @Override
    public List<AnnotationTask> findReferencingTasks(String documentId) {
        return jdbc.query("""
                SELECT * FROM annotation_task
                WHERE document_id = ?
                """, ANNOTATION_TASK, documentId);
    }

    @Override
    public boolean isTeachingDocumentOwnedBy(String documentId, String teacherId) {
        Boolean owned = jdbc.queryForObject("""
                SELECT EXISTS(
                    SELECT 1 FROM teaching_question_current q
                    JOIN teaching_class c ON c.class_id = q.class_id
                    WHERE q.document_id = ? AND c.teacher_id = ?
                )
                """, Boolean.class, documentId, teacherId);
        return Boolean.TRUE.equals(owned);
    }
}
