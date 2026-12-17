package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.QuestionStatus;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.DiagramReview;
import com.seii.legal.data.entity.ExpertQuestion;
import com.seii.legal.data.entity.ExpertReply;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.repository.AdjudicationRepository;
import com.seii.legal.data.repository.DataConflictException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcAdjudicationRepository implements AdjudicationRepository {

    private static final RowMapper<AdjudicationRecord> ADJUDICATION_RECORD = (rs, index) -> new AdjudicationRecord(
            rs.getString("decision_id"), rs.getString("task_id"), rs.getString("document_id"),
            RoundType.valueOf(rs.getString("round_type")), rs.getString("round_id"),
            rs.getString("conflict_id"), rs.getString("difference_type"), rs.getString("difference_object"),
            rs.getString("value_a"), rs.getString("value_b"), rs.getString("decision_method"),
            rs.getString("outcome"), rs.getString("arbiter_id"),
            rs.getObject("decided_at", LocalDateTime.class), rs.getString("element_version_id"),
            rs.getString("relation_version_id"), rs.getString("diagram_id"),
            rs.getString("reason"), rs.getString("expert_reply_id"),
            rs.getString("conflict_kind"), rs.getObject("target_start", Integer.class),
            rs.getObject("target_end", Integer.class), rs.getString("selected_annotator_id"),
            rs.getString("selected_payload"));

    private static final RowMapper<ExpertQuestion> EXPERT_QUESTION = (rs, index) -> new ExpertQuestion(
            rs.getString("question_id"), rs.getString("task_id"), rs.getString("document_id"),
            rs.getString("conflict_id"), rs.getString("expert_id"), rs.getString("content"),
            QuestionStatus.valueOf(rs.getString("status")), rs.getObject("asked_at", LocalDateTime.class),
            rs.getObject("replied_at", LocalDateTime.class), rs.getString("round_id"),
            rs.getObject("conflict_start", Integer.class), rs.getObject("conflict_end", Integer.class),
            rs.getString("conflict_text"), rs.getString("task_name_snapshot"),
            rs.getString("document_title_snapshot"), rs.getString("guide_clause"));

    private static final RowMapper<ExpertReply> EXPERT_REPLY = (rs, index) -> new ExpertReply(
            rs.getString("reply_id"), rs.getString("question_id"), rs.getString("expert_id"),
            rs.getString("content"), rs.getObject("replied_at", LocalDateTime.class));

    private static final RowMapper<DiagramReview> DIAGRAM_REVIEW = (rs, index) -> new DiagramReview(
            rs.getString("review_id"), rs.getString("task_id"), rs.getString("document_id"),
            rs.getString("diagram_id"), rs.getString("reviewer_id"),
            rs.getObject("reviewed_at", LocalDateTime.class), rs.getString("outcome"),
            JsonLists.decode(rs.getString("errors"), JsonLists.STRINGS),
            rs.getString("round_id"));

    private static final RowMapper<FinalVersion> FINAL_VERSION = (rs, index) -> new FinalVersion(
            rs.getString("final_version_id"), rs.getString("task_id"), rs.getString("document_id"),
            rs.getString("round_id"), VersionType.valueOf(rs.getString("version_type")),
            rs.getString("cut_version_id"), rs.getString("element_version_id"),
            rs.getString("relation_version_id"), rs.getString("diagram_id"), rs.getString("guide_version"),
            rs.getString("confirmed_by"), rs.getObject("confirmed_at", LocalDateTime.class),
            rs.getString("status"));

    private final JdbcTemplate jdbc;

    public JdbcAdjudicationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private void requireOpenRound(String roundId, String taskId, String documentId, RoundType type) {
        // FOR UPDATE 让同一轮次内的裁定/确认串行化，配合下面的重复检查实现并发幂等。
        var rounds = jdbc.queryForList("""
                SELECT round_type FROM task_round WHERE round_id=? AND task_id=? AND document_id=?
                    AND closed_at IS NULL FOR UPDATE
                """, String.class, roundId, taskId, documentId);
        if (rounds.isEmpty() || (type != null && !type.name().equals(rounds.get(0)))) {
            throw new DataConflictException("轮次不匹配或已关闭");
        }
    }

    @Override
    @Transactional
    public String saveDecision(AdjudicationRecord record) {
        requireOpenRound(record.roundId(), record.taskId(), record.documentId(), record.round());
        Long existing = jdbc.queryForObject("""
                SELECT COUNT(*) FROM adjudication_decision WHERE round_id=? AND conflict_id=?
                """, Long.class, record.roundId(), record.conflictId());
        if (existing != null && existing > 0) {
            throw new DataConflictException("该冲突已经裁定");
        }
        String id = JdbcRows.id(record.decisionId());
        try {
            jdbc.update("""
                    INSERT INTO adjudication_decision
                        (decision_id, task_id, document_id, round_type, round_id, conflict_id,
                         conflict_kind, target_start, target_end, selected_annotator_id, selected_payload,
                         difference_type, difference_object, value_a, value_b, decision_method, outcome,
                         arbiter_id, decided_at, element_version_id, relation_version_id, diagram_id,
                         reason, expert_reply_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, record.taskId(), record.documentId(), record.round() == null ? null : record.round().name(),
                    record.roundId(), record.conflictId(), record.conflictKind(), record.targetStart(),
                    record.targetEnd(), record.selectedAnnotatorId(), record.selectedPayload(),
                    record.differenceType(), record.differenceObject(),
                    record.valueA(), record.valueB(), record.method(), record.result(), record.arbiterId(),
                    record.decidedAt(), record.elementVersionId(), record.relationVersionId(), record.diagramId(),
                    record.reason(), record.expertReplyId());
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("该冲突已经裁定");
        }
        return id;
    }

    @Override
    @Transactional
    public void updateDecision(AdjudicationRecord record) {
        requireOpenRound(record.roundId(), record.taskId(), record.documentId(), record.round());
        int changed;
        try {
            changed = jdbc.update("""
                    UPDATE adjudication_decision SET conflict_id=?, conflict_kind=?, target_start=?, target_end=?,
                        selected_annotator_id=?, selected_payload=?,
                        difference_type=?, difference_object=?, value_a=?, value_b=?,
                        decision_method=?, outcome=?, arbiter_id=?, decided_at=?, reason=?, expert_reply_id=?
                    WHERE round_id=? AND decision_id=?
                    """,
                    record.conflictId(), record.conflictKind(), record.targetStart(), record.targetEnd(),
                    record.selectedAnnotatorId(), record.selectedPayload(),
                    record.differenceType(), record.differenceObject(), record.valueA(), record.valueB(),
                    record.method(), record.result(), record.arbiterId(), record.decidedAt(), record.reason(),
                    record.expertReplyId(), record.roundId(), record.decisionId());
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("该冲突已经裁定");
        }
        if (changed == 0) throw new DataConflictException("该冲突尚未裁定，无法更新");
    }

    @Override
    public List<AdjudicationRecord> findDecisions(String taskId, String documentId, RoundType round) {
        return jdbc.query("""
                SELECT d.* FROM adjudication_decision d JOIN task_round r ON r.round_id=d.round_id
                WHERE r.task_id=? AND r.document_id=? AND r.round_type=? AND r.closed_at IS NULL
                ORDER BY d.decided_at,d.decision_id
                """, ADJUDICATION_RECORD, taskId, documentId, round.name());
    }

    @Override
    public List<AdjudicationRecord> findDecisionsByRound(String roundId) {
        return jdbc.query("SELECT * FROM adjudication_decision WHERE round_id=? ORDER BY decided_at,decision_id",
                ADJUDICATION_RECORD, roundId);
    }

    @Override
    @Transactional
    public void deleteDecisionsByRound(String roundId) {
        if (roundId == null || roundId.isBlank()) {
            return;
        }
        jdbc.update("DELETE FROM adjudication_decision WHERE round_id=?", roundId);
    }

    @Override
    @Transactional
    public String saveExpertQuestion(ExpertQuestion question) {
        String id = JdbcRows.id(question.questionId());
        try {
            jdbc.update("""
                    INSERT INTO expert_question
                        (question_id, task_id, document_id, conflict_id, expert_id, content, status, asked_at,
                         replied_at, round_id, conflict_start, conflict_end, conflict_text,
                         task_name_snapshot, document_title_snapshot, guide_clause)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, question.taskId(), question.documentId(), question.conflictId(), question.expertId(),
                    question.content(), question.status() == null ? null : question.status().name(),
                    question.askedAt(), question.repliedAt(), question.roundId(), question.conflictStart(),
                    question.conflictEnd(), question.conflictText(), question.taskNameSnapshot(),
                    question.documentTitleSnapshot(), question.guideClause());
        } catch (DuplicateKeyException duplicate) {
            // 唯一索引（round_id + conflict_id，仅 PENDING）把并发重复提问收敛为同一冲突下的单条问题。
            throw new DataConflictException("该冲突已有待回复的专家问题");
        }
        return id;
    }

    @Override
    public Optional<ExpertQuestion> findExpertQuestion(String questionId) {
        return jdbc.query("SELECT * FROM expert_question WHERE question_id=?",
                EXPERT_QUESTION, questionId).stream().findFirst();
    }

    @Override
    public PageResult<ExpertQuestion> findExpertQuestions(String expertId, QuestionStatus status, int page, int size) {
        String filter = status == null ? null : status.name();
        // 只把已经进入或完成裁定阶段的任务问题送到专家收件箱；草稿/未开始/已撤回任务的问题属于历史脏数据。
        return JdbcRows.page(jdbc, EXPERT_QUESTION,
                """
                expert_question WHERE expert_id=? AND (? IS NULL OR status=?)
                  AND task_id IN (
                    SELECT task_id FROM annotation_task
                    WHERE status IN ('CUTTING_PENDING','CUTTING_CONFIRMED','STRUCTURED_PENDING','REOPENED','CONFIRMED')
                  )
                """,
                "asked_at DESC, question_id", page, size, expertId, filter, filter);
    }

    @Override
    public List<ExpertQuestion> findExpertQuestionsByTask(String taskId, QuestionStatus status) {
        String filter = status == null ? null : status.name();
        return jdbc.query("""
                SELECT * FROM expert_question WHERE task_id=? AND (? IS NULL OR status=?)
                ORDER BY asked_at, question_id
                """, EXPERT_QUESTION, taskId, filter, filter);
    }

    @Override
    public Optional<ExpertQuestion> findPendingExpertQuestion(String taskId, String conflictId) {
        // 仅作为迁移前数据的回退：新数据一定带 round_id，由 findPendingExpertQuestionByRound 负责。
        return jdbc.query("""
                SELECT * FROM expert_question
                WHERE task_id=? AND conflict_id=? AND status='PENDING' AND round_id IS NULL
                ORDER BY asked_at DESC, question_id DESC LIMIT 1
                """, EXPERT_QUESTION, taskId, conflictId).stream().findFirst();
    }

    @Override
    public Optional<ExpertQuestion> findPendingExpertQuestionByRound(String roundId, String conflictId) {
        return jdbc.query("""
                SELECT * FROM expert_question
                WHERE round_id=? AND conflict_id=? AND status='PENDING'
                ORDER BY asked_at DESC, question_id DESC LIMIT 1
                """, EXPERT_QUESTION, roundId, conflictId).stream().findFirst();
    }

    @Override
    public List<ExpertQuestion> findExpertQuestionsByRound(String roundId) {
        return jdbc.query("""
                SELECT * FROM expert_question WHERE round_id=?
                ORDER BY asked_at, question_id
                """, EXPERT_QUESTION, roundId);
    }

    @Override
    @Transactional
    public String saveExpertReply(ExpertReply reply) {
        // 只有待回复状态的问题可以写入回复：既避免重复点击产生两条回复，也避免并发覆盖。
        int changed = jdbc.update("""
                UPDATE expert_question SET status='REPLIED', replied_at=?
                WHERE question_id=? AND expert_id=? AND status='PENDING'
                """, reply.repliedAt(), reply.questionId(), reply.expertId());
        if (changed == 0) throw new DataConflictException("该问题已回复或专家不匹配，请勿重复提交");
        String id = JdbcRows.id(reply.replyId());
        jdbc.update("""
                INSERT INTO expert_reply
                    (reply_id, question_id, expert_id, content, replied_at)
                VALUES (?, ?, ?, ?, ?)
                """,
                id, reply.questionId(), reply.expertId(), reply.content(), reply.repliedAt());
        return id;
    }

    @Override
    public Optional<ExpertReply> findLatestExpertReply(String questionId) {
        return jdbc.query("""
                SELECT * FROM expert_reply WHERE question_id=?
                ORDER BY replied_at DESC, reply_id DESC LIMIT 1
                """, EXPERT_REPLY, questionId).stream().findFirst();
    }

    @Override
    public Optional<ExpertReply> findExpertReply(String replyId) {
        return jdbc.query("SELECT * FROM expert_reply WHERE reply_id=?", EXPERT_REPLY, replyId)
                .stream().findFirst();
    }

    @Override
    public void updateQuestionStatus(String questionId, QuestionStatus status) {
        if (jdbc.update("UPDATE expert_question SET status=? WHERE question_id=?", status.name(), questionId) == 0)
            throw new DataConflictException("问题不存在");
    }

    @Override
    public List<DiagramReview> findDiagramReviews(String taskId, String documentId) {
        return jdbc.query("SELECT * FROM diagram_review WHERE task_id=? AND document_id=? ORDER BY reviewed_at,review_id",
                DIAGRAM_REVIEW, taskId, documentId);
    }

    @Override
    public void saveDiagramReview(DiagramReview review) {
        jdbc.update("""
                INSERT INTO diagram_review
                    (review_id, task_id, document_id, round_id, diagram_id, reviewer_id, reviewed_at, outcome, errors)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                JdbcRows.id(review.reviewId()), review.taskId(), review.documentId(),
                review.roundId(), review.diagramId(),
                review.reviewerId(), review.reviewedAt(), review.result(), JsonLists.encode(review.errors()));
    }

    @Override
    @Transactional
    public void deleteDiagramReviews(String taskId, String documentId) {
        if (taskId == null || taskId.isBlank() || documentId == null || documentId.isBlank()) {
            return;
        }
        jdbc.update("DELETE FROM diagram_review WHERE task_id=? AND document_id=?", taskId, documentId);
    }

    @Override
    @Transactional
    public void deleteFinalVersions(String taskId, String documentId, VersionType versionType) {
        if (taskId == null || taskId.isBlank() || documentId == null || documentId.isBlank()
                || versionType == null) {
            return;
        }
        jdbc.update("DELETE FROM final_version WHERE task_id=? AND document_id=? AND version_type=?",
                taskId, documentId, versionType.name());
    }

    @Override
    @Transactional
    public String saveFinalVersion(FinalVersion version) {
        requireOpenRound(version.roundId(), version.taskId(), version.documentId(),
                version.versionType() == VersionType.CUTTING ? RoundType.CUTTING : null);
        try {
            String id = JdbcRows.id(version.finalVersionId());
            jdbc.update("""
                    INSERT INTO final_version
                        (final_version_id, task_id, document_id, round_id, version_type, cut_version_id, element_version_id, relation_version_id, diagram_id, guide_version, confirmed_by, confirmed_at, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, version.taskId(), version.documentId(), version.roundId(),
                    version.versionType() == null ? null : version.versionType().name(), version.cutVersionId(),
                    version.elementVersionId(), version.relationVersionId(), version.diagramId(), version.guideVersion(),
                    version.confirmedBy(), version.confirmedAt(), version.status());
            return id;
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("本轮该类型的版本已经确认");
        }
    }

    @Override
    public Optional<FinalVersion> findFinalVersion(String taskId, String documentId) {
        return findFinalVersion(taskId, documentId, VersionType.FINAL);
    }

    @Override
    public Optional<FinalVersion> findFinalVersion(String taskId, String documentId, VersionType versionType) {
        return jdbc.query("""
                SELECT f.* FROM final_version f JOIN task_round r ON r.round_id=f.round_id
                WHERE r.task_id=? AND r.document_id=? AND f.version_type=?
                ORDER BY f.confirmed_at DESC, f.final_version_id LIMIT 1
                """, FINAL_VERSION, taskId, documentId, versionType.name()).stream().findFirst();
    }

    @Override
    public Optional<FinalVersion> findFinalVersionByRound(String roundId, VersionType versionType) {
        return jdbc.query("SELECT * FROM final_version WHERE round_id=? AND version_type=?",
                FINAL_VERSION, roundId, versionType.name()).stream().findFirst();
    }

    @Override
    public void confirmTask(String taskId, String confirmerId, LocalDateTime time) {
        if (jdbc.update("UPDATE annotation_task SET status='CONFIRMED', updated_by=?, updated_at=? WHERE task_id=?",
                confirmerId, time, taskId) == 0) throw new DataConflictException("任务不存在");
    }
}
