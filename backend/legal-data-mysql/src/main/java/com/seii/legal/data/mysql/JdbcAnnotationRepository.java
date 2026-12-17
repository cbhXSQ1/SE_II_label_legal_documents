package com.seii.legal.data.mysql;

import com.fasterxml.jackson.core.type.TypeReference;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Draft;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DataConflictException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcAnnotationRepository implements AnnotationRepository {
    private static final String SELECT = """
            SELECT s.submission_id, r.task_id, r.document_id, r.round_type, s.round_id,
                   s.annotator_id, s.submitted_at, s.guide_version, s.content, s.status, s.return_reason
            FROM annotation_submission s JOIN task_round r ON r.round_id = s.round_id
            """;
    private static final RowMapper<Submission> ROW = (rs, index) -> new Submission(
            rs.getString("submission_id"), rs.getString("task_id"), rs.getString("document_id"),
            RoundType.valueOf(rs.getString("round_type")), rs.getString("round_id"),
            rs.getString("annotator_id"), rs.getObject("submitted_at", LocalDateTime.class),
            rs.getString("guide_version"), rs.getString("content"),
            SubmissionStatus.valueOf(rs.getString("status")), rs.getString("return_reason"));

    private static final String CUT_SELECT = """
            SELECT c.version_id, r.task_id, r.document_id, c.annotator_id, r.round_type,
                   c.round_id, c.cut_points, c.paragraph_ids, c.saved_at
            FROM cut_version c JOIN task_round r ON r.round_id = c.round_id
            """;
    private static final RowMapper<CutVersion> CUT_ROW = (rs, index) -> new CutVersion(
            rs.getString("version_id"), rs.getString("task_id"), rs.getString("document_id"),
            rs.getString("annotator_id"), RoundType.valueOf(rs.getString("round_type")), rs.getString("round_id"),
            JsonLists.decode(rs.getString("cut_points"), JsonLists.STRINGS),
            JsonLists.decode(rs.getString("paragraph_ids"), JsonLists.STRINGS),
            rs.getObject("saved_at", LocalDateTime.class));
    private static final TypeReference<List<Element>> ELEMENTS = new TypeReference<>() {};
    private static final TypeReference<List<Relation>> RELATIONS = new TypeReference<>() {};

    private static final RowMapper<Diagram> DIAGRAM = (rs, index) -> new Diagram(
            rs.getString("diagram_id"), rs.getString("relation_version_id"),
            JsonLists.decode(rs.getString("nodes"), JsonLists.STRINGS),
            JsonLists.decode(rs.getString("edges"), JsonLists.STRINGS), rs.getString("layout"),
            rs.getInt("version"), rs.getString("review_status"), rs.getString("created_by"),
            rs.getObject("created_at", LocalDateTime.class), rs.getString("round_id"),
            rs.getString("author_role"), rs.getBoolean("authoritative"));

    private static final RowMapper<Draft> DRAFT = (rs, index) -> new Draft(
            rs.getString("task_id"), rs.getString("document_id"), rs.getString("annotator_id"),
            rs.getString("round_id"), rs.getString("cut_json"), rs.getString("elements_json"),
            rs.getString("relations_json"), rs.getString("diagram_json"),
            rs.getObject("saved_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public JdbcAnnotationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String saveSubmission(Submission submission, String requestId) {
        if (requestId == null || requestId.isBlank() || submission.status() != SubmissionStatus.SUBMITTED) {
            throw new IllegalArgumentException("正式提交需要请求标识及 SUBMITTED 状态");
        }
        List<Boolean> open = jdbc.query("""
                SELECT closed_at IS NULL FROM task_round
                WHERE round_id = ? AND task_id = ? AND document_id = ? AND round_type = ? FOR UPDATE
                """, (rs, i) -> rs.getBoolean(1), submission.roundId(), submission.taskId(),
                submission.documentId(), submission.round().name());
        if (open.isEmpty()) {
            throw new DataConflictException("轮次与任务、文书或轮次类型不匹配");
        }

        Optional<String> receipt = findReceipt(submission, requestId, false);
        if (receipt.isPresent()) {
            return receipt.get();
        }
        if (!open.get(0)) {
            return findReceipt(submission, requestId, true)
                    .orElseThrow(() -> new DataConflictException("轮次已关闭"));
        }

        String id = submission.submissionId() == null ? UUID.randomUUID().toString() : submission.submissionId();
        try {
            jdbc.update("""
                    INSERT INTO annotation_submission
                        (submission_id, round_id, annotator_id, request_id, guide_version, content, submitted_at, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'SUBMITTED')
                    """, id, submission.roundId(), submission.annotatorId(), requestId, submission.guideVersion(),
                    submission.content(), submission.submittedAt());
        } catch (DuplicateKeyException duplicate) {
            Optional<String> existing = findReceipt(submission, requestId, true);
            if (existing.isPresent()) {
                return existing.get();
            }
            boolean alreadySubmitted = !jdbc.queryForList("""
                    SELECT submission_id FROM annotation_submission
                    WHERE round_id = ? AND annotator_id = ? AND active_slot = 1 FOR SHARE
                    """, String.class, submission.roundId(), submission.annotatorId()).isEmpty();
            throw new DataConflictException(alreadySubmitted ? "本轮已经提交" : "提交标识重复");
        }
        jdbc.update("""
                INSERT INTO submission_status_log(submission_id, old_status, new_status, reason, audit_note, changed_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, "NONE", SubmissionStatus.SUBMITTED.name(), "提交标注", null,
                submission.submittedAt());
        return id;
    }

    @Override
    public Optional<Submission> findSubmissionByRequest(String annotatorId, String requestId) {
        if (annotatorId == null || annotatorId.isBlank() || requestId == null || requestId.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query(SELECT + """
                WHERE s.annotator_id = ? AND s.request_id = ?
                """, ROW, annotatorId, requestId).stream().findFirst();
    }

    private Optional<String> findReceipt(Submission submission, String requestId, boolean currentRead) {
        String sql = """
                SELECT submission_id, round_id, guide_version, content FROM annotation_submission
                WHERE annotator_id = ? AND request_id = ?
                """;
        return jdbc.query(sql + (currentRead ? "FOR SHARE" : ""), (rs, i) -> {
            if (!submission.roundId().equals(rs.getString("round_id"))
                    || !submission.guideVersion().equals(rs.getString("guide_version"))
                    || !submission.content().equals(rs.getString("content"))) {
                throw new DataConflictException("同一请求标识携带了不同的提交内容");
            }
            return rs.getString("submission_id");
        }, submission.annotatorId(), requestId).stream().findFirst();
    }

    @Override
    public List<Submission> findSubmissions(String taskId, String documentId, RoundType round, String annotatorId) {
        return jdbc.query(SELECT + """
                WHERE r.task_id = ? AND r.document_id = ? AND r.round_type = ? AND r.closed_at IS NULL
                  AND s.active_slot = 1 AND (? IS NULL OR s.annotator_id = ?)
                ORDER BY s.submitted_at, s.submission_id
                """, ROW, taskId, documentId, round.name(), annotatorId, annotatorId);
    }

    @Override
    public List<Submission> findSubmissionsByRound(String roundId, String annotatorId) {
        return jdbc.query(SELECT + """
                WHERE s.round_id = ? AND (? IS NULL OR s.annotator_id = ?)
                ORDER BY s.submitted_at, s.submission_id
                """, ROW, roundId, annotatorId, annotatorId);
    }

    @Override
    public void lockRound(String roundId) {
        jdbc.queryForObject("SELECT round_id FROM task_round WHERE round_id = ? FOR UPDATE",
                String.class, roundId);
    }

    @Override
    @Transactional
    public void updateSubmissionStatus(String submissionId, SubmissionStatus status, String returnReason, String auditNote) {
        List<String> previous = jdbc.query("""
                SELECT s.status FROM task_round r JOIN annotation_submission s ON s.round_id = r.round_id
                WHERE s.submission_id = ? AND r.closed_at IS NULL FOR UPDATE
                """, (rs, i) -> rs.getString(1), submissionId);
        if (previous.isEmpty()) {
            throw new DataConflictException("提交不存在或轮次已关闭");
        }
        jdbc.update("UPDATE annotation_submission SET status = ?, return_reason = ? WHERE submission_id = ?",
                status.name(), returnReason, submissionId);
        jdbc.update("""
                INSERT INTO submission_status_log(submission_id, old_status, new_status, reason, audit_note)
                VALUES (?, ?, ?, ?, ?)
                """, submissionId, previous.get(0), status.name(), returnReason, auditNote);
    }

    @Override
    public String saveCutVersion(CutVersion version) {
        String id = idOrNew(version.versionId());
        try {
            int inserted = jdbc.update("""
                    INSERT INTO cut_version(version_id, round_id, annotator_id, cut_points, paragraph_ids, saved_at)
                    SELECT ?, round_id, ?, ?, ?, ? FROM task_round
                    WHERE round_id = ? AND task_id = ? AND document_id = ? AND round_type = ?
                    """, id, version.annotatorId(), JsonLists.encode(version.cutPoints()),
                    JsonLists.encode(version.paragraphIds()), version.savedAt(), version.roundId(),
                    version.taskId(), version.documentId(), version.round().name());
            if (inserted == 0) {
                throw new DataConflictException("轮次与任务、文书或轮次类型不匹配");
            }
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("切分版本标识重复");
        }
        return id;
    }

    @Override
    public Optional<CutVersion> findCutVersion(String versionId) {
        return jdbc.query(CUT_SELECT + "WHERE c.version_id = ?", CUT_ROW, versionId).stream().findFirst();
    }

    @Override
    public Optional<CutVersion> findCutVersion(String taskId, String documentId, String annotatorId, RoundType round) {
        return jdbc.query(CUT_SELECT + """
                WHERE r.task_id = ? AND r.document_id = ? AND c.annotator_id <=> ?
                  AND r.round_type = ? AND r.closed_at IS NULL
                ORDER BY c.saved_at DESC, c.revision DESC LIMIT 1
                """, CUT_ROW, taskId, documentId, annotatorId, round.name()).stream().findFirst();
    }

    @Override
    public Optional<CutVersion> findCutVersionByRound(String roundId, String annotatorId) {
        return jdbc.query(CUT_SELECT + """
                WHERE c.round_id = ? AND c.annotator_id <=> ?
                ORDER BY c.saved_at DESC, c.revision DESC LIMIT 1
                """, CUT_ROW, roundId, annotatorId).stream().findFirst();
    }

    @Override
    public String saveElements(String cutVersionId, List<Element> elements) {
        String versionId = UUID.randomUUID().toString();
        List<Element> snapshot = snapshotElements(cutVersionId, versionId, elements);
        int inserted = jdbc.update("""
                INSERT INTO element_version(version_id, cut_version_id, elements)
                SELECT ?, version_id, ? FROM cut_version WHERE version_id = ?
                """, versionId, JsonLists.encode(snapshot), cutVersionId);
        if (inserted == 0) {
            throw new DataConflictException("切分版本不存在");
        }
        return versionId;
    }

    static List<Element> snapshotElements(String cutVersionId, String versionId, List<Element> elements) {
        return elements.stream().map(e -> new Element(
                idOrNew(e.elementId()), cutVersionId, versionId, e.paragraph(), e.typeCode(), e.subtype(),
                e.sequence(), e.startOffset(), e.endOffset(), e.proposition(), e.difficultQuestion(),
                e.content(), e.reason()
        )).toList();
    }

    @Override
    public List<Element> findElements(String cutVersionId) {
        return readSnapshot("""
                SELECT elements FROM element_version WHERE cut_version_id = ? ORDER BY revision DESC LIMIT 1
                """, cutVersionId, ELEMENTS);
    }

    @Override
    public List<Element> findElementsByVersion(String elementVersionId) {
        return readSnapshot("SELECT elements FROM element_version WHERE version_id = ?", elementVersionId, ELEMENTS);
    }

    @Override
    public Optional<String> findLatestElementVersion(String cutVersionId) {
        return jdbc.queryForList("""
                SELECT version_id FROM element_version WHERE cut_version_id = ? ORDER BY revision DESC LIMIT 1
                """, String.class, cutVersionId).stream().findFirst();
    }

    @Override
    public String saveRelations(String elementVersionId, List<Relation> relations) {
        String versionId = UUID.randomUUID().toString();
        List<Relation> snapshot = relations.stream().map(r -> new Relation(
                idOrNew(r.relationId()), elementVersionId, r.relationNo(), r.type(), r.elementIds(),
                r.direction(), r.formalExpression(), r.nestingLevel()
        )).toList();
        int inserted = jdbc.update("""
                INSERT INTO relation_version(version_id, element_version_id, relations)
                SELECT ?, version_id, ? FROM element_version WHERE version_id = ?
                """, versionId, JsonLists.encode(snapshot), elementVersionId);
        if (inserted == 0) {
            throw new DataConflictException("要素版本不存在");
        }
        return versionId;
    }

    @Override
    public List<Relation> findRelations(String elementVersionId) {
        return readSnapshot("""
                SELECT relations FROM relation_version WHERE element_version_id = ? ORDER BY revision DESC LIMIT 1
                """, elementVersionId, RELATIONS);
    }

    @Override
    public List<Relation> findRelationsByVersion(String relationVersionId) {
        return readSnapshot("SELECT relations FROM relation_version WHERE version_id = ?", relationVersionId, RELATIONS);
    }

    @Override
    public Optional<String> findLatestRelationVersion(String elementVersionId) {
        return jdbc.queryForList("""
                SELECT version_id FROM relation_version WHERE element_version_id = ? ORDER BY revision DESC LIMIT 1
                """, String.class, elementVersionId).stream().findFirst();
    }

    private <T> List<T> readSnapshot(String sql, String id, TypeReference<List<T>> type) {
        return jdbc.query(sql, (rs, index) -> JsonLists.decode(rs.getString(1), type), id)
                .stream().findFirst().orElseGet(List::of);
    }

    private static String idOrNew(String id) {
        return id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
    }

    @Override
    public String saveDiagram(Diagram diagram) {
        String id = JdbcRows.id(diagram.diagramId());
        jdbc.update("""
            INSERT INTO annotation_diagram (diagram_id, relation_version_id, round_id, nodes, edges, layout,
                                             version, review_status, created_by, author_role, authoritative, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE relation_version_id = VALUES(relation_version_id),
                                    round_id = VALUES(round_id),
                                    nodes = VALUES(nodes),
                                    edges = VALUES(edges),
                                    layout = VALUES(layout),
                                    version = VALUES(version),
                                    review_status = VALUES(review_status),
                                    created_by = VALUES(created_by),
                                    author_role = VALUES(author_role),
                                    authoritative = VALUES(authoritative),
                                    created_at = VALUES(created_at)
            """,
                id,
                diagram.relationVersionId(),
                diagram.roundId(),
                JsonLists.encode(diagram.nodes()),
                JsonLists.encode(diagram.edges()),
                diagram.layout(),
                diagram.version(),
                diagram.reviewStatus(),
                diagram.createdBy(),
                diagram.authorRole(),
                diagram.authoritative(),
                diagram.createdAt());
        return id;
    }

    @Override
    public Optional<Diagram> findDiagram(String diagramId) {
        return jdbc.query("SELECT * FROM annotation_diagram WHERE diagram_id=?", DIAGRAM, diagramId).stream().findFirst();
    }

    @Override
    public Optional<Diagram> findDiagramByRelationVersion(String relationVersionId) {
        return jdbc.query("SELECT * FROM annotation_diagram WHERE relation_version_id=? ORDER BY version DESC, created_at DESC, diagram_id LIMIT 1", DIAGRAM, relationVersionId).stream().findFirst();
    }

    @Override
    public Optional<Diagram> findDiagramByRound(String roundId, String annotatorId) {
        return jdbc.query("""
                SELECT d.* FROM annotation_diagram d
                JOIN relation_version rv ON rv.version_id = d.relation_version_id
                JOIN element_version ev ON ev.version_id = rv.element_version_id
                JOIN cut_version cv ON cv.version_id = ev.cut_version_id
                WHERE cv.round_id = ? AND (? IS NULL OR cv.annotator_id <=> ?)
                ORDER BY d.version DESC, d.created_at DESC, d.diagram_id DESC LIMIT 1
                """, DIAGRAM, roundId, annotatorId, annotatorId).stream().findFirst();
    }

    @Override
    public Optional<Diagram> findDiagramInRound(String diagramId, String roundId) {
        return jdbc.query("""
                SELECT d.* FROM annotation_diagram d
                JOIN relation_version rv ON rv.version_id = d.relation_version_id
                JOIN element_version ev ON ev.version_id = rv.element_version_id
                JOIN cut_version cv ON cv.version_id = ev.cut_version_id
                WHERE d.diagram_id = ? AND cv.round_id = ?
                """, DIAGRAM, diagramId, roundId).stream().findFirst();
    }

    @Override
    public Optional<Diagram> findAuthoritativeDiagram(String roundId) {
        return jdbc.query("""
                SELECT * FROM annotation_diagram
                WHERE round_id=? AND authoritative=1
                ORDER BY version DESC, created_at DESC, diagram_id DESC LIMIT 1
                """, DIAGRAM, roundId).stream().findFirst();
    }

    @Override
    public void invalidateAuthoritativeDiagrams(String roundId) {
        if (roundId == null || roundId.isBlank()) {
            return;
        }
        jdbc.update("UPDATE annotation_diagram SET authoritative=0 WHERE round_id=?", roundId);
    }

    @Override
    @Transactional
    public void deleteUnifiedCutVersion(String roundId, String annotatorId) {
        if (roundId == null || roundId.isBlank()) {
            return;
        }
        List<String> cutIds = annotatorId == null || annotatorId.isBlank()
                ? jdbc.queryForList("SELECT version_id FROM cut_version WHERE round_id=? AND annotator_id IS NULL",
                        String.class, roundId)
                : jdbc.queryForList("SELECT version_id FROM cut_version WHERE round_id=? AND annotator_id=?",
                        String.class, roundId, annotatorId);
        if (cutIds.isEmpty()) {
            return;
        }
        List<String> elementIds = inClause(jdbc, "SELECT version_id FROM element_version WHERE cut_version_id IN",
                cutIds);
        List<String> relationIds = elementIds.isEmpty() ? List.of()
                : inClause(jdbc, "SELECT version_id FROM relation_version WHERE element_version_id IN", elementIds);
        List<String> diagramIds = relationIds.isEmpty() ? List.of()
                : inClause(jdbc, "SELECT diagram_id FROM annotation_diagram WHERE relation_version_id IN", relationIds);
        if (!diagramIds.isEmpty()) {
            jdbc.update("DELETE FROM diagram_review WHERE diagram_id IN (" + placeholders(diagramIds.size()) + ")",
                    diagramIds.toArray());
            jdbc.update("DELETE FROM final_version WHERE diagram_id IN ("
                    + placeholders(diagramIds.size()) + ")", diagramIds.toArray());
            updateIn(jdbc, "UPDATE adjudication_decision SET diagram_id=NULL WHERE diagram_id IN", diagramIds);
        }
        if (!relationIds.isEmpty()) {
            jdbc.update("DELETE FROM final_version WHERE relation_version_id IN ("
                    + placeholders(relationIds.size()) + ")", relationIds.toArray());
            updateIn(jdbc, "UPDATE adjudication_decision SET relation_version_id=NULL WHERE relation_version_id IN",
                    relationIds);
        }
        if (!elementIds.isEmpty()) {
            jdbc.update("DELETE FROM final_version WHERE element_version_id IN ("
                    + placeholders(elementIds.size()) + ")", elementIds.toArray());
            updateIn(jdbc, "UPDATE adjudication_decision SET element_version_id=NULL WHERE element_version_id IN",
                    elementIds);
        }
        jdbc.update("DELETE FROM final_version WHERE cut_version_id IN ("
                + placeholders(cutIds.size()) + ")", cutIds.toArray());
        if (!diagramIds.isEmpty()) {
            jdbc.update("DELETE FROM annotation_diagram WHERE diagram_id IN ("
                    + placeholders(diagramIds.size()) + ")", diagramIds.toArray());
        }
        if (!relationIds.isEmpty()) {
            jdbc.update("DELETE FROM relation_version WHERE version_id IN ("
                    + placeholders(relationIds.size()) + ")", relationIds.toArray());
        }
        if (!elementIds.isEmpty()) {
            jdbc.update("DELETE FROM element_version WHERE version_id IN ("
                    + placeholders(elementIds.size()) + ")", elementIds.toArray());
        }
        jdbc.update("DELETE FROM cut_version WHERE version_id IN ("
                + placeholders(cutIds.size()) + ")", cutIds.toArray());
    }

    private static List<String> inClause(JdbcTemplate jdbc, String selectPrefix, List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return jdbc.queryForList(selectPrefix + " (" + placeholders(values.size()) + ")",
                String.class, values.toArray());
    }

    private static void updateIn(JdbcTemplate jdbc, String updatePrefix, List<String> values) {
        if (values == null || values.isEmpty()) {
            return;
        }
        jdbc.update(updatePrefix + " (" + placeholders(values.size()) + ")", values.toArray());
    }

    private static String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    @Override
    public Optional<String> findElementVersionByRelationVersion(String relationVersionId) {
        return jdbc.queryForList("""
                SELECT element_version_id FROM relation_version WHERE version_id = ?
                """, String.class, relationVersionId).stream().findFirst();
    }

    @Override
    @Transactional
    public void saveDraft(Draft draft) {
        var open = jdbc.queryForList("""
                SELECT round_id FROM task_round WHERE round_id=? AND task_id=? AND document_id=?
                  AND closed_at IS NULL FOR SHARE
                """, String.class, draft.roundId(), draft.taskId(), draft.documentId());
        if (open.isEmpty()) throw new DataConflictException("轮次不存在、已关闭或与文书不匹配");
        jdbc.update("""
            INSERT INTO annotation_draft (task_id, document_id, annotator_id, round_id, cut_json, elements_json, relations_json, diagram_json, saved_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE task_id = VALUES(task_id),
                                    document_id = VALUES(document_id),
                                    cut_json = VALUES(cut_json),
                                    elements_json = VALUES(elements_json),
                                    relations_json = VALUES(relations_json),
                                    diagram_json = VALUES(diagram_json),
                                    saved_at = VALUES(saved_at)
            """,
                draft.taskId(),
                draft.documentId(),
                draft.annotatorId(),
                draft.roundId(),
                draft.cutJson(),
                draft.elementsJson(),
                draft.relationsJson(),
                draft.diagramJson(),
                draft.savedAt());
    }

    @Override
    public Optional<Draft> findDraft(String taskId, String documentId, String annotatorId) {
        return jdbc.query("""
                SELECT d.* FROM annotation_draft d WHERE d.annotator_id=? AND d.round_id=(
                    SELECT r.round_id FROM task_round r LEFT JOIN annotation_task t ON t.task_id=r.task_id
                    WHERE r.task_id=? AND r.document_id=? AND r.closed_at IS NULL
                    ORDER BY (r.round_type = CASE WHEN t.status IN ('CUTTING_CONFIRMED','STRUCTURED_PENDING','CONFIRMED')
                            THEN 'STRUCTURED' ELSE 'CUTTING' END) DESC, r.opened_at DESC LIMIT 1)
                """, DRAFT, annotatorId, taskId, documentId).stream().findFirst();
    }

    @Override
    public Optional<Draft> findDraftByRound(String roundId, String annotatorId) {
        return jdbc.query("SELECT * FROM annotation_draft WHERE round_id=? AND annotator_id=?", DRAFT, roundId, annotatorId).stream().findFirst();
    }

    @Override
    public void deleteDraftByRound(String roundId, String annotatorId) {
        jdbc.update("DELETE FROM annotation_draft WHERE round_id=? AND annotator_id=?", roundId, annotatorId);
    }
}
