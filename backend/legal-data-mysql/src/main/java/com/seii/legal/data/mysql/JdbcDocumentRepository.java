package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.DuplicateDocumentException;
import java.time.LocalDateTime;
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
            rs.getString("scope"), SystemType.valueOf(rs.getString("source_system")));

    private static final RowMapper<CaseInfo> CASE_INFO = (rs, index) -> new CaseInfo(
            rs.getString("case_no"), rs.getString("case_name"), rs.getString("court"), rs.getString("judge"),
            rs.getString("parties"), rs.getString("cause"), rs.getString("filing_date"), rs.getString("extra"));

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
                        (document_id, title, case_no, document_type, content, file_id, uploader_id, uploaded_at, scope, source_system)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, document.title(), caseNo, document.documentType(), document.content(), document.fileId(),
                    document.uploaderId(), document.uploadedAt(), document.scope(),
                    document.sourceSystem() == null ? null : document.sourceSystem().name());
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
    public PageResult<Document> search(String keyword, SystemType system, int page, int size) {
        String query = keyword == null ? "" : keyword;
        String source = system == null ? null : system.name();
        return JdbcRows.page(jdbc, DOCUMENT, """
                legal_document WHERE (? IS NULL OR source_system=?) AND
                    (INSTR(title,?)>0 OR INSTR(case_no,?)>0)
                """, "uploaded_at DESC, document_id", page, size, source, source, query, query);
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
        jdbc.update("""
                INSERT INTO document_case
                    (case_no, case_name, court, judge, parties, cause, filing_date, extra, document_id, auto_parsed, manual_edited, operator_id, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE case_no=VALUES(case_no),
                    case_name=VALUES(case_name),
                    court=VALUES(court),
                    judge=VALUES(judge),
                    parties=VALUES(parties),
                    cause=VALUES(cause),
                    filing_date=VALUES(filing_date),
                    extra=VALUES(extra),
                    auto_parsed=VALUES(auto_parsed),
                    manual_edited=VALUES(manual_edited),
                    operator_id=VALUES(operator_id),
                    updated_at=VALUES(updated_at)
                """,
                caseNo, caseInfo.caseName(), caseInfo.court(), caseInfo.judge(), caseInfo.parties(), caseInfo.cause(),
                caseInfo.filingDate(), caseInfo.extra(), documentId, autoParsed, manualEdited, operatorId, time);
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
}
