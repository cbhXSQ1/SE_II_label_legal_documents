package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.TaskAssignment;
import com.seii.legal.data.entity.TaskChangeLog;
import com.seii.legal.data.entity.TaskProgress;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.TaskRepository;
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
public class JdbcTaskRepository implements TaskRepository {
    private static final String SELECT = """
            SELECT round_id, task_id, document_id, round_type, sequence_no, opened_at, closed_at
            FROM task_round
            """;
    private static final RowMapper<TaskRound> ROW = (rs, index) -> {
        LocalDateTime closed = rs.getObject("closed_at", LocalDateTime.class);
        return new TaskRound(rs.getString("round_id"), rs.getString("task_id"),
                rs.getString("document_id"), RoundType.valueOf(rs.getString("round_type")),
                rs.getInt("sequence_no"), closed == null ? "OPEN" : "CLOSED",
                rs.getObject("opened_at", LocalDateTime.class), closed);
    };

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

    public JdbcTaskRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String saveRound(TaskRound round) {
        if (round.closedAt() != null || (round.status() != null && !"OPEN".equals(round.status()))) {
            throw new IllegalArgumentException("新建轮次必须处于打开状态");
        }
        String id = round.roundId() == null ? UUID.randomUUID().toString() : round.roundId();
        try {
            jdbc.update("""
                    INSERT INTO task_round(round_id, task_id, document_id, round_type, sequence_no, opened_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, id, round.taskId(), round.documentId(), round.type().name(), round.sequence(), round.openedAt());
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("轮次标识或序号重复，或同类型轮次尚未关闭");
        }
        return id;
    }

    @Override
    public Optional<TaskRound> findRound(String roundId) {
        return jdbc.query(SELECT + "WHERE round_id = ?", ROW, roundId).stream().findFirst();
    }

    @Override
    public Optional<TaskRound> findCurrentRound(String taskId, String documentId, RoundType type) {
        return jdbc.query(SELECT + "WHERE task_id = ? AND document_id = ? AND round_type = ? AND closed_at IS NULL",
                ROW, taskId, documentId, type.name()).stream().findFirst();
    }

    @Override
    public List<TaskRound> findRounds(String taskId, String documentId) {
        return jdbc.query(SELECT + "WHERE task_id = ? AND document_id = ? ORDER BY sequence_no, opened_at, round_id",
                ROW, taskId, documentId);
    }

    @Override
    public void closeRound(String roundId, LocalDateTime time) {
        if (time == null) {
            throw new IllegalArgumentException("关闭轮次需要关闭时间");
        }
        int changed = jdbc.update("""
                UPDATE task_round SET closed_at = ?
                WHERE round_id = ? AND closed_at IS NULL AND opened_at <= ?
                """, time, roundId, time);
        if (changed != 1) {
            throw new DataConflictException("轮次不存在、已关闭或关闭时间早于开启时间");
        }
    }

    @Override
    public boolean isRoundSubmitted(String roundId) {
        if (roundId == null || roundId.isBlank()) {
            return false;
        }
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM round_submission WHERE round_id=?", Integer.class, roundId);
        return count != null && count > 0;
    }

    @Override
    public void markRoundSubmitted(String roundId, String taskId, String documentId,
                                   String roundType, String submittedBy, LocalDateTime time) {
        jdbc.update("""
                INSERT INTO round_submission(round_id, task_id, document_id, round_type, submitted_by, submitted_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE submitted_by=VALUES(submitted_by), submitted_at=VALUES(submitted_at)
                """, roundId, taskId, documentId, roundType, submittedBy, time);
    }

    @Override
    public void withdrawRoundSubmission(String roundId, LocalDateTime time) {
        jdbc.update("DELETE FROM round_submission WHERE round_id=?", roundId);
    }

    @Override
    public void reopenRound(String roundId) {
        int changed = jdbc.update("UPDATE task_round SET closed_at = NULL WHERE round_id = ?", roundId);
        if (changed == 0) {
            throw new DataConflictException("轮次不存在，无法重新打开");
        }
    }

    @Override
    public String save(AnnotationTask task) {
        String id = JdbcRows.id(task.taskId());
        jdbc.update("""
            INSERT INTO annotation_task (task_id, source_system, name, description, deadline, guide_version, document_id, annotator_ids, arbiter_id, final_reviewer_id, status, draft_allowed, publisher_id, published_at, withdraw_reason, workflow)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
                id,
                task.system() == null ? null : task.system().name(),
                task.name(),
                task.description(),
                task.deadline(),
                task.guideVersion(),
                task.documentId(),
                JsonLists.encode(task.annotatorIds()),
                task.arbiterId(),
                task.effectiveFinalReviewerId(),
                task.status() == null ? null : task.status().name(),
                task.draftAllowed(),
                task.publisherId(),
                task.publishedAt(),
                task.withdrawReason(),
                TaskWorkflowJson.encode(task.workflow()));
        return id;
    }

    @Override
    public Optional<AnnotationTask> findById(String taskId) {
        return jdbc.query("SELECT * FROM annotation_task WHERE task_id=?", ANNOTATION_TASK, taskId).stream().findFirst();
    }

    @Override
    public void update(String taskId, AnnotationTask changes, String operatorId, LocalDateTime time) {
        int changed = jdbc.update("""
                UPDATE annotation_task SET name=?, description=?, deadline=?, guide_version=?, document_id=?,
                    annotator_ids=?, arbiter_id=?, final_reviewer_id=?, status=?, draft_allowed=?, withdraw_reason=?, workflow=?,
                    updated_by=?, updated_at=?
                WHERE task_id=? AND status <> 'CONFIRMED'
                """, changes.name(), changes.description(), changes.deadline(), changes.guideVersion(),
                changes.documentId(), JsonLists.encode(changes.annotatorIds()), changes.arbiterId(),
                changes.effectiveFinalReviewerId(),
                changes.status().name(), changes.draftAllowed(), changes.withdrawReason(),
                TaskWorkflowJson.encode(changes.workflow()), operatorId, time, taskId);
        if (changed == 0) throw new DataConflictException("任务不存在或任务已确认");
    }

    @Override
    public void updateStatus(String taskId, TaskStatus status, String operatorId, LocalDateTime time) {        // 发布状态首次落库时补写发布时间，其它状态流转保持原发布时间不变
        jdbc.update("""
                UPDATE annotation_task
                SET status=?, updated_by=?, updated_at=?,
                    published_at = CASE WHEN ? IN ('PUBLISHED', 'CUTTING_CONFIRMED')
                        AND published_at IS NULL THEN ? ELSE published_at END
                WHERE task_id=?
                """, status.name(), operatorId, time, status.name(), time, taskId);
    }

    @Override
    @Transactional
    public void delete(String taskId) {
        // 草稿不会产生提交、裁定或最终版本；仍按依赖顺序清理，避免外键残留。
        jdbc.update("DELETE FROM annotation_draft WHERE task_id=?", taskId);
        jdbc.update("DELETE FROM task_round WHERE task_id=?", taskId);
        jdbc.update("DELETE FROM task_change_log WHERE task_id=?", taskId);
        jdbc.update("DELETE FROM guide_reference WHERE object_type='TASK' AND object_id=?", taskId);
        jdbc.update("DELETE FROM annotation_task WHERE task_id=?", taskId);
    }

    @Override
    public void saveAssignment(String taskId, List<String> annotatorIds, String arbiterId, LocalDateTime time) {
        jdbc.update("UPDATE annotation_task SET annotator_ids=?, arbiter_id=?, assigned_at=? WHERE task_id=?",
                JsonLists.encode(annotatorIds), arbiterId, time, taskId);
    }

    @Override
    public Optional<TaskAssignment> findAssignment(String taskId) {
        return jdbc.query("SELECT * FROM annotation_task WHERE task_id=? AND assigned_at IS NOT NULL",
                (rs, index) -> new TaskAssignment(taskId, JsonLists.decode(rs.getString("annotator_ids"), JsonLists.STRINGS),
                        rs.getString("arbiter_id"), rs.getObject("assigned_at", LocalDateTime.class)), taskId)
                .stream().findFirst();
    }

    @Override
    public PageResult<AnnotationTask> findByManager(String managerId, int page, int size) {
        return JdbcRows.page(jdbc, ANNOTATION_TASK, "annotation_task WHERE publisher_id=?",
                "published_at DESC, task_id", page, size, managerId);
    }

    @Override
    public PageResult<AnnotationTask> findByManager(String managerId, String keyword, int page, int size) {
        String query = keyword == null ? "" : keyword.strip();
        if (query.isEmpty()) {
            return findByManager(managerId, page, size);
        }
        return JdbcRows.page(jdbc, ANNOTATION_TASK,
                "annotation_task WHERE publisher_id=? AND (INSTR(name,?)>0 OR INSTR(description,?)>0)",
                "published_at DESC, task_id", page, size, managerId, query, query);
    }

    @Override
    public PageResult<AnnotationTask> findByArbiter(String arbiterId, int page, int size) {
        return JdbcRows.page(jdbc, ANNOTATION_TASK,
                "annotation_task WHERE (arbiter_id=? OR final_reviewer_id=?) AND status NOT IN ('DRAFT','WITHDRAWN')",
                "published_at DESC, task_id", page, size, arbiterId, arbiterId);
    }

    @Override
    public PageResult<AnnotationTask> findByArbiter(String arbiterId, String keyword, int page, int size) {
        String query = keyword == null ? "" : keyword.strip();
        if (query.isEmpty()) {
            return findByArbiter(arbiterId, page, size);
        }
        return JdbcRows.page(jdbc, ANNOTATION_TASK,
                "annotation_task WHERE (arbiter_id=? OR final_reviewer_id=?) AND status NOT IN ('DRAFT','WITHDRAWN')"
                        + " AND (INSTR(name,?)>0 OR INSTR(description,?)>0)",
                "published_at DESC, task_id", page, size, arbiterId, arbiterId, query, query);
    }

    @Override
    public PageResult<AnnotationTask> findByAnnotator(String annotatorId, int page, int size) {
        return JdbcRows.page(jdbc, ANNOTATION_TASK,
                "annotation_task WHERE JSON_CONTAINS(annotator_ids, JSON_QUOTE(?))"
                        + " AND status NOT IN ('DRAFT','WITHDRAWN')",
                "published_at DESC, task_id", page, size, annotatorId);
    }

    @Override
    public PageResult<AnnotationTask> findByAnnotator(String annotatorId, String keyword, int page, int size) {
        String query = keyword == null ? "" : keyword.strip();
        if (query.isEmpty()) {
            return findByAnnotator(annotatorId, page, size);
        }
        return JdbcRows.page(jdbc, ANNOTATION_TASK,
                "annotation_task WHERE JSON_CONTAINS(annotator_ids, JSON_QUOTE(?))"
                        + " AND status NOT IN ('DRAFT','WITHDRAWN')"
                        + " AND (INSTR(name,?)>0 OR INSTR(description,?)>0)",
                "published_at DESC, task_id", page, size, annotatorId, query, query);
    }

    @Override
    public PageResult<AnnotationTask> findAll(SystemType system, int page, int size) {
        return JdbcRows.page(jdbc, ANNOTATION_TASK, "annotation_task WHERE (? IS NULL OR source_system=?)",
                "published_at DESC, task_id", page, size, system == null ? null : system.name(), system == null ? null : system.name());
    }

    @Override
    public PageResult<AnnotationTask> findAll(SystemType system, String keyword, int page, int size) {
        String query = keyword == null ? "" : keyword.strip();
        if (query.isEmpty()) {
            return findAll(system, page, size);
        }
        String source = system == null ? null : system.name();
        return JdbcRows.page(jdbc, ANNOTATION_TASK,
                "annotation_task WHERE (? IS NULL OR source_system=?) AND (INSTR(name,?)>0 OR INSTR(description,?)>0)",
                "published_at DESC, task_id", page, size, source, source, query, query);
    }

    @Override
    public boolean isDocumentParticipant(String accountId, String documentId) {
        if (accountId == null || accountId.isBlank() || documentId == null || documentId.isBlank()) {
            return false;
        }
        Boolean exists = jdbc.queryForObject("""
                SELECT EXISTS(
                    SELECT 1 FROM annotation_task
                    WHERE document_id = ?
                      AND (publisher_id = ? OR arbiter_id = ? OR final_reviewer_id = ?
                           OR JSON_CONTAINS(annotator_ids, JSON_QUOTE(?)))
                )
                """, Boolean.class, documentId, accountId, accountId, accountId, accountId);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public TaskProgress findProgress(String taskId) {
        return jdbc.query("""
                WITH task AS (
                    SELECT task_id, annotator_ids, source_system, status FROM annotation_task WHERE task_id=?
                ), ranked AS (
                    SELECT r.round_id, ROW_NUMBER() OVER (PARTITION BY r.document_id ORDER BY
                        (r.closed_at IS NULL) DESC,
                        (r.closed_at IS NULL AND r.round_type = CASE WHEN t.status IN
                            ('CUTTING_CONFIRMED','STRUCTURED_PENDING','CONFIRMED') THEN 'STRUCTURED' ELSE 'CUTTING' END) DESC,
                        r.sequence_no DESC, r.opened_at DESC, r.round_id) AS position_no
                    FROM task_round r JOIN task t ON t.task_id=r.task_id
                ), selected AS (SELECT round_id FROM ranked WHERE position_no=1)
                SELECT (SELECT annotator_ids FROM task) AS assigned_ids,
                    (SELECT COUNT(DISTINCT s.annotator_id) FROM annotation_submission s
                        JOIN selected r ON r.round_id=s.round_id CROSS JOIN task t
                        WHERE s.active_slot=1 AND JSON_CONTAINS(t.annotator_ids,JSON_QUOTE(s.annotator_id))) AS submitted,
                    (SELECT COUNT(DISTINCT d.round_id,d.conflict_id) FROM adjudication_decision d
                        JOIN selected r ON r.round_id=d.round_id) AS conflicts,
                    (SELECT COUNT(*) FROM final_version f JOIN selected r ON r.round_id=f.round_id
                        WHERE f.version_type='FINAL') AS confirmed
                """, (rs, index) -> {
                    List<String> assigned = JsonLists.decode(rs.getString("assigned_ids"), JsonLists.STRINGS);
                    int expected = assigned == null ? 0 : (int) assigned.stream().distinct().count();
                    int submitted = rs.getInt("submitted");
                    return new TaskProgress(expected, submitted, expected - submitted,
                            rs.getInt("conflicts"), rs.getInt("confirmed"));
                }, taskId).get(0);
    }

    @Override
    public void saveChangeLog(TaskChangeLog log) {
        jdbc.update("""
            INSERT INTO task_change_log (task_id, operator_id, changed_at, action, before_status, after_status, reason)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """,
                log.taskId(),
                log.operatorId(),
                log.time(),
                log.action(),
                log.beforeStatus() == null ? null : log.beforeStatus().name(),
                log.afterStatus() == null ? null : log.afterStatus().name(),
                log.reason());
    }
}
