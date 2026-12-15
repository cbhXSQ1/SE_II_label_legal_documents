package com.seii.legal.data.mysql;

import com.fasterxml.jackson.core.type.TypeReference;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AnswerItem;
import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.AnswerTiming;
import com.seii.legal.data.entity.DifferenceItem;
import com.seii.legal.data.entity.Exercise;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.LearningRecord;
import com.seii.legal.data.entity.LearningStat;
import com.seii.legal.data.entity.PointScoreRow;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.entity.TeacherFeedback;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.TeachingRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcTeachingRepository implements TeachingRepository {
    private final JdbcTemplate jdbc;

    public JdbcTeachingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<KnowledgePoint> KNOWLEDGE_POINT = (rs, index) -> new KnowledgePoint(
            rs.getString("point_id"), rs.getString("name"), rs.getString("description"),
            rs.getString("parent_id"), rs.getString("category"), rs.getString("teacher_id"),
            rs.getObject("created_at", LocalDateTime.class), rs.getString("difficulty"));

    private static final RowMapper<LearningMaterial> LEARNING_MATERIAL = (rs, index) -> new LearningMaterial(
            rs.getString("material_id"), rs.getString("title"), rs.getString("content"),
            JsonLists.decode(rs.getString("point_ids"), JsonLists.STRINGS), rs.getString("file_id"),
            rs.getString("class_id"), rs.getString("status"), rs.getString("created_by"),
            rs.getObject("created_at", LocalDateTime.class), rs.getString("type"),
            rs.getString("guide_version"), rs.getObject("published_at", LocalDateTime.class));

    private static final RowMapper<LearningRecord> LEARNING_RECORD = (rs, index) -> new LearningRecord(
            rs.getString("student_id"), rs.getString("material_id"),
            rs.getObject("read_at", LocalDateTime.class), rs.getInt("duration_seconds"),
            rs.getObject("first_read_at", LocalDateTime.class));

    private static final RowMapper<Question> QUESTION = (rs, index) -> new Question(
            rs.getString("question_id"), rs.getString("class_id"), rs.getString("teacher_id"),
            rs.getString("type"), rs.getString("stem"), rs.getString("document_id"),
            rs.getString("difficulty"),
            JsonLists.decode(rs.getString("point_ids"), JsonLists.STRINGS),
            rs.getString("standard_json"),
            JsonLists.decode(rs.getString("options"), JsonLists.STRINGS), rs.getString("answer"),
            rs.getString("guide_version"), rs.getInt("version"), rs.getString("status"));

    private static final RowMapper<Exercise> EXERCISE = (rs, index) -> new Exercise(
            rs.getString("exercise_id"), rs.getString("class_id"), rs.getString("teacher_id"),
            rs.getString("name"), null,
            rs.getObject("deadline", LocalDateTime.class), rs.getString("status"),
            rs.getObject("created_at", LocalDateTime.class), rs.getString("description"),
            rs.getBoolean("allow_redo"), rs.getString("guide_version"),
            rs.getObject("published_at", LocalDateTime.class), rs.getBoolean("answers_published"),
            rs.getString("mode"), rs.getBoolean("ai_review_enabled"), rs.getString("ai_review_timing"));

    private static final RowMapper<AnswerRecord> ANSWER_RECORD = (rs, index) -> new AnswerRecord(
            rs.getString("answer_id"), rs.getString("exercise_id"), rs.getString("student_id"),
            rs.getString("question_id"), rs.getString("answer"),
            rs.getObject("submitted_at", LocalDateTime.class), rs.getDouble("score"),
            rs.getString("status"), rs.getString("feedback"), rs.getString("teacher_id"));

    private static final TypeReference<List<DifferenceItem>> DIFFERENCES =
            new TypeReference<>() {};

    private static final RowMapper<AnswerItem> ANSWER_ITEM = (rs, index) -> new AnswerItem(
            rs.getString("item_id"), rs.getString("answer_id"), rs.getString("question_id"),
            rs.getString("answer"), rs.getDouble("score"),
            JsonLists.decode(rs.getString("differences"), DIFFERENCES),
            rs.getInt("question_version"));

    private static final RowMapper<AnswerTiming> ANSWER_TIMING = (rs, index) -> new AnswerTiming(
            rs.getString("answer_id"), rs.getObject("started_at", LocalDateTime.class),
            rs.getObject("completed_at", LocalDateTime.class), rs.getLong("duration_seconds"));

    private static final RowMapper<PointScoreRow> POINT_SCORE_ROW = (rs, index) -> new PointScoreRow(
            rs.getString("point_id"), rs.getString("student_id"), rs.getString("answer_id"),
            rs.getDouble("score"), rs.getString("status"),
            rs.getObject("submitted_at", LocalDateTime.class));

    private static final RowMapper<TeacherFeedback> TEACHER_FEEDBACK = (rs, index) -> new TeacherFeedback(
            rs.getString("answer_id"), rs.getString("teacher_id"), rs.getString("content"),
            rs.getObject("created_at", LocalDateTime.class));

    @Transactional
    @Override
    public String saveKnowledgePoint(KnowledgePoint point) {
        String id = JdbcRows.id(point.pointId());
        try {
            if (point.pointId() != null && findKnowledgePoint(id).isPresent()) {
                jdbc.update("UPDATE knowledge_point SET name=?, description=?, parent_id=?, category=?, teacher_id=?, difficulty=? WHERE point_id=?",
                        point.name(), point.description(), point.parentId(), point.category(), point.teacherId(),
                        point.difficulty(), id);
            } else {
                jdbc.update("""
                    INSERT INTO knowledge_point (point_id, name, description, parent_id, category, teacher_id, created_at, difficulty)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                        id,
                        point.name(),
                        point.description(),
                        point.parentId(),
                        point.category(),
                        point.teacherId(),
                        point.createdAt(),
                        point.difficulty());
            }
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("知识点名称已经存在");
        }
        return id;
    }

    @Override
    public Optional<KnowledgePoint> findKnowledgePoint(String pointId) {
        return jdbc.query("SELECT * FROM knowledge_point WHERE point_id = ?", KNOWLEDGE_POINT, pointId).stream().findFirst();
    }

    @Transactional
    @Override
    public void deleteKnowledgePoint(String pointId) {
        if (jdbc.queryForList("SELECT point_id FROM knowledge_point WHERE point_id=? FOR UPDATE", String.class, pointId).isEmpty()) {
            return;
        }
        removePointLinks("learning_material", "material_id", pointId);
        removePointLinks("teaching_question_version", "question_id", pointId);
        jdbc.update("UPDATE knowledge_point SET parent_id = NULL WHERE parent_id = ?", pointId);
        jdbc.update("DELETE FROM knowledge_point WHERE point_id = ?", pointId);
    }

    private void lockPoints(List<String> pointIds) {
        if (pointIds == null || pointIds.isEmpty()) return;
        var ids = pointIds.stream().distinct().sorted().toList();
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        var found = jdbc.queryForList("SELECT point_id FROM knowledge_point WHERE point_id IN ("
                + placeholders + ") ORDER BY point_id FOR SHARE", String.class, ids.toArray());
        if (found.size() != ids.size()) throw new DataConflictException("关联的知识点已不存在");
    }

    private void removePointLinks(String table, String key, String pointId) {
        String select = "SELECT " + key + ", point_ids FROM " + table
                + " WHERE JSON_CONTAINS(point_ids, JSON_QUOTE(?)) FOR UPDATE";
        var links = jdbc.query(select, (rs, index) -> java.util.Map.entry(rs.getString(1),
                JsonLists.decode(rs.getString(2), JsonLists.STRINGS)), pointId);
        for (var link : links) {
            var remaining = link.getValue().stream().filter(id -> !pointId.equals(id)).toList();
            jdbc.update("UPDATE " + table + " SET point_ids = ? WHERE " + key + " = ?",
                    JsonLists.encode(remaining), link.getKey());
        }
    }

    @Override
    public PageResult<KnowledgePoint> findKnowledgePoints(String teacherId, String category, int page, int size) {
        return JdbcRows.page(jdbc, KNOWLEDGE_POINT, "knowledge_point WHERE teacher_id = ? AND (? IS NULL OR category = ?)",
                "created_at DESC, point_id", page, size, teacherId, category, category);
    }

    @Override
    @Transactional
    public String saveMaterial(LearningMaterial material) {
        lockPoints(material.pointIds());
        String id = JdbcRows.id(material.materialId());
        jdbc.update("""
            INSERT INTO learning_material (material_id, title, content, point_ids, file_id, class_id, status,
                                           created_by, created_at, type, guide_version, published_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE title = VALUES(title),
                                    content = VALUES(content),
                                    point_ids = VALUES(point_ids),
                                    file_id = VALUES(file_id),
                                    class_id = VALUES(class_id),
                                    status = VALUES(status),
                                    created_by = VALUES(created_by),
                                    created_at = VALUES(created_at),
                                    type = VALUES(type),
                                    guide_version = VALUES(guide_version),
                                    published_at = VALUES(published_at)
            """,
                id,
                material.title(),
                material.content(),
                JsonLists.encode(material.pointIds()),
                material.fileId(),
                material.classId(),
                material.status(),
                material.createdBy(),
                material.createdAt(),
                material.type(),
                material.guideVersion(),
                material.publishedAt());
        return id;
    }

    @Override
    public Optional<LearningMaterial> findMaterial(String materialId) {
        return jdbc.query("SELECT * FROM learning_material WHERE material_id = ?", LEARNING_MATERIAL, materialId).stream().findFirst();
    }

    @Override
    public List<LearningMaterial> findMaterialsByFileId(String fileId) {
        if (fileId == null || fileId.isBlank()) {
            return List.of();
        }
        return jdbc.query("SELECT * FROM learning_material WHERE file_id = ?", LEARNING_MATERIAL, fileId);
    }

    @Override
    @Transactional
    public String saveQuestion(Question question) {
        lockPoints(question.pointIds());
        String id = JdbcRows.id(question.questionId());
        LocalDateTime now = LocalDateTime.now();
        // 题库条目：只保存归属、状态和当前版本指针
        jdbc.update("""
            INSERT INTO teaching_question
                (question_id, class_id, teacher_id, status, latest_version, created_at, removed_at)
            VALUES (?, ?, ?, ?, ?, ?, NULL)
            ON DUPLICATE KEY UPDATE class_id = VALUES(class_id),
                                    teacher_id = VALUES(teacher_id),
                                    status = VALUES(status),
                                    latest_version = GREATEST(latest_version, VALUES(latest_version)),
                                    removed_at = NULL
            """,
                id, question.classId(), question.teacherId(),
                question.status() == null ? "PUBLISHED" : question.status(),
                Math.max(1, question.version()), now);
        // 内容快照：PK(question_id, version)，之后只追加不原地改
        jdbc.update("""
            INSERT INTO teaching_question_version
                (question_id, version, type, stem, document_id, difficulty, point_ids,
                 standard_json, options, answer, guide_version, created_at, created_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE question_id = VALUES(question_id)
            """,
                id, Math.max(1, question.version()), question.type(), question.stem(),
                question.documentId(), question.difficulty(),
                JsonLists.encode(question.pointIds()), question.standardJson(),
                JsonLists.encode(question.options()), question.answer(),
                question.guideVersion(), now, question.teacherId());
        return id;
    }

    @Override
    public Optional<Question> findQuestion(String questionId) {
        return jdbc.query("SELECT * FROM teaching_question_current WHERE question_id = ?",
                QUESTION, questionId).stream().findFirst();
    }

    @Override
    public Optional<Question> findQuestionVersion(String questionId, int version) {
        return jdbc.query("""
                SELECT v.question_id, q.class_id, q.teacher_id, q.status,
                       v.version, v.type, v.stem, v.document_id, v.difficulty, v.point_ids,
                       v.standard_json, v.options, v.answer, v.guide_version
                FROM teaching_question_version v
                JOIN teaching_question q ON q.question_id = v.question_id
                WHERE v.question_id = ? AND v.version = ?
                """, QUESTION, questionId, version).stream().findFirst();
    }

    @Override
    public List<Question> findExerciseQuestions(String exerciseId) {
        return jdbc.query("""
                SELECT v.question_id, q.class_id, q.teacher_id, q.status,
                       v.version, v.type, v.stem, v.document_id, v.difficulty, v.point_ids,
                       v.standard_json, v.options, v.answer, v.guide_version
                FROM exercise_question eq
                JOIN teaching_question q ON q.question_id = eq.question_id
                JOIN teaching_question_version v
                  ON v.question_id = eq.question_id AND v.version = eq.question_version
                WHERE eq.exercise_id = ?
                ORDER BY eq.sort_no
                """, QUESTION, exerciseId);
    }

    @Override
    public int removeQuestionFromBank(String questionId, String teacherId, LocalDateTime time) {
        return jdbc.update("""
                UPDATE teaching_question
                SET status = 'REMOVED', removed_at = ?
                WHERE question_id = ? AND teacher_id = ? AND status <> 'REMOVED'
                """, time, questionId, teacherId);
    }

    @Override
    @Transactional
    public boolean purgeQuestionIfUnreferenced(String questionId) {
        List<Integer> versions = jdbc.queryForList(
                "SELECT version FROM teaching_question_version WHERE question_id = ?",
                Integer.class, questionId);
        for (Integer version : versions) {
            if (version == null) {
                continue;
            }
            if (hasExerciseReference(questionId, version) || hasAnswerReference(questionId, version)) {
                continue;
            }
            jdbc.update("DELETE FROM teaching_question_version WHERE question_id = ? AND version = ?",
                    questionId, version);
        }
        Integer remaining = jdbc.queryForObject(
                "SELECT COUNT(*) FROM teaching_question_version WHERE question_id = ?",
                Integer.class, questionId);
        if (remaining != null && remaining > 0) {
            return false;
        }
        // 版本已全部清理；题库条目也没有任何引用，可以物理删除
        return jdbc.update("DELETE FROM teaching_question WHERE question_id = ?", questionId) > 0;
    }

    @Override
    public boolean hasExerciseReference(String questionId, int version) {
        Boolean exists = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM exercise_question
                              WHERE question_id = ? AND question_version = ?)
                """, Boolean.class, questionId, version);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public boolean hasAnswerReference(String questionId, int version) {
        Boolean exists = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM exercise_answer_item
                              WHERE question_id = ? AND question_version = ?)
                """, Boolean.class, questionId, version);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public String saveExercise(Exercise exercise) {
        String id = JdbcRows.id(exercise.exerciseId());
        jdbc.update("""
            INSERT INTO exercise (exercise_id, class_id, teacher_id, name, deadline, status,
                                  created_at, description, allow_redo, guide_version, published_at,
                                  answers_published, mode, ai_review_enabled, ai_review_timing)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE class_id = VALUES(class_id),
                                    teacher_id = VALUES(teacher_id),
                                    name = VALUES(name),
                                    deadline = VALUES(deadline),
                                    status = VALUES(status),
                                    description = VALUES(description),
                                    allow_redo = VALUES(allow_redo),
                                    guide_version = VALUES(guide_version),
                                    published_at = VALUES(published_at),
                                    answers_published = VALUES(answers_published),
                                    mode = VALUES(mode),
                                    ai_review_enabled = VALUES(ai_review_enabled),
                                    ai_review_timing = VALUES(ai_review_timing)
            """,
                id, exercise.classId(), exercise.teacherId(), exercise.name(),
                exercise.deadline(), exercise.status(), exercise.createdAt(),
                exercise.description(), exercise.allowRedo(), exercise.guideVersion(),
                exercise.publishedAt(), exercise.answersPublished(),
                exercise.mode(), exercise.aiReviewEnabled(), exercise.aiReviewTiming());
        syncExerciseQuestions(id, exercise.questionIds());
        return id;
    }

    private void syncExerciseQuestions(String exerciseId, List<String> questionIds) {
        List<String> requested = questionIds == null ? List.of() : questionIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        List<String> current = jdbc.queryForList(
                "SELECT question_id FROM exercise_question WHERE exercise_id = ? ORDER BY sort_no",
                String.class, exerciseId);
        if (current.equals(requested)) {
            // 题目集合没变：保留原版本绑定，避免已发布练习被悄悄升级到新版本。
            return;
        }
        jdbc.update("DELETE FROM exercise_question WHERE exercise_id = ?", exerciseId);
        int sort = 1;
        for (String questionId : requested) {
            Integer latest = jdbc.query("""
                    SELECT latest_version FROM teaching_question
                    WHERE question_id = ? AND status <> 'REMOVED'
                    """, (rs, index) -> rs.getInt(1), questionId).stream().findFirst().orElse(null);
            if (latest == null) {
                throw new DataConflictException("题目不存在或已从题库移除：" + questionId);
            }
            jdbc.update("""
                    INSERT INTO exercise_question(exercise_id, sort_no, question_id, question_version)
                    VALUES (?, ?, ?, ?)
                    """, exerciseId, sort++, questionId, latest);
        }
    }

    @Override
    public Optional<Exercise> findExercise(String exerciseId) {
        return jdbc.query("SELECT * FROM exercise WHERE exercise_id = ?", EXERCISE, exerciseId)
                .stream().findFirst()
                .map(exercise -> withQuestionIds(exercise,
                        questionIdsOf(List.of(exercise.exerciseId()))));
    }

    private List<String> questionIdsOf(List<String> exerciseIds) {
        if (exerciseIds == null || exerciseIds.isEmpty()) {
            return List.of();
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(exerciseIds.size(), "?"));
        return jdbc.queryForList("""
                SELECT question_id FROM exercise_question
                WHERE exercise_id IN (""" + placeholders + """
                )
                ORDER BY sort_no
                """, String.class, exerciseIds.toArray());
    }

    private Map<String, List<String>> questionIdsByExercise(List<String> exerciseIds) {
        Map<String, List<String>> result = new java.util.HashMap<>();
        if (exerciseIds == null || exerciseIds.isEmpty()) {
            return result;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(exerciseIds.size(), "?"));
        jdbc.query("""
                SELECT exercise_id, question_id FROM exercise_question
                WHERE exercise_id IN (""" + placeholders + """
                )
                ORDER BY exercise_id, sort_no
                """, rs -> {
            result.computeIfAbsent(rs.getString(1), key -> new java.util.ArrayList<>())
                    .add(rs.getString(2));
        }, (Object[]) exerciseIds.toArray());
        return result;
    }

    private static Exercise withQuestionIds(Exercise exercise, List<String> questionIds) {
        return new Exercise(exercise.exerciseId(), exercise.classId(), exercise.teacherId(),
                exercise.name(), questionIds, exercise.deadline(), exercise.status(),
                exercise.createdAt(), exercise.description(), exercise.allowRedo(),
                exercise.guideVersion(), exercise.publishedAt(), exercise.answersPublished(),
                exercise.mode(), exercise.aiReviewEnabled(), exercise.aiReviewTiming());
    }

    @Override
    public void updateMaterialStatus(String materialId, String status, String operatorId, LocalDateTime time) {
        jdbc.update("UPDATE learning_material SET status = ?, updated_by = ?, updated_at = ? WHERE material_id = ?",
                status, operatorId, time, materialId);
    }

    @Override
    public PageResult<LearningMaterial> findMaterials(String classId, String status, int page, int size) {
        return JdbcRows.page(jdbc, LEARNING_MATERIAL, "learning_material WHERE class_id = ? AND (? IS NULL OR status = ?)",
                "created_at DESC, material_id", page, size, classId, status, status);
    }

    @Override
    public void updateExerciseStatus(String exerciseId, String status, String operatorId, LocalDateTime time) {
        jdbc.update("UPDATE exercise SET status = ?, updated_by = ?, updated_at = ? WHERE exercise_id = ?",
                status, operatorId, time, exerciseId);
    }

    @Override
    public void updateExerciseAnswersPublished(String exerciseId, boolean published, String operatorId,
            LocalDateTime time) {
        jdbc.update("UPDATE exercise SET answers_published = ?, updated_by = ?, updated_at = ? WHERE exercise_id = ?",
                published, operatorId, time, exerciseId);
    }

    @Override
    public PageResult<Exercise> findExercises(String classId, String status, int page, int size) {
        PageResult<Exercise> found = JdbcRows.page(jdbc, EXERCISE,
                "exercise WHERE class_id = ? AND (? IS NULL OR status = ?)",
                "created_at DESC, exercise_id", page, size, classId, status, status);
        Map<String, List<String>> ids = questionIdsByExercise(
                found.records().stream().map(Exercise::exerciseId).toList());
        List<Exercise> records = found.records().stream()
                .map(exercise -> withQuestionIds(exercise,
                        ids.getOrDefault(exercise.exerciseId(), List.of())))
                .toList();
        return new PageResult<>(records, found.total(), found.page(), found.size());
    }

    @Override
    public void saveLearningRecord(LearningRecord record) {
        jdbc.update("""
            INSERT INTO learning_record (student_id, material_id, read_at, duration_seconds, first_read_at)
            VALUES (?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE read_at = VALUES(read_at),
                                    duration_seconds = VALUES(duration_seconds),
                                    first_read_at = COALESCE(first_read_at, VALUES(first_read_at))
            """,
                record.studentId(),
                record.materialId(),
                record.readAt(),
                record.durationSeconds(),
                record.firstReadAt());
    }

    @Override
    public void addLearningDuration(String studentId, String materialId, int seconds, LocalDateTime readAt) {
        int bounded = Math.max(0, Math.min(seconds, 3600));
        jdbc.update("""
                INSERT INTO learning_record (student_id, material_id, read_at, duration_seconds, first_read_at)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE read_at = VALUES(read_at),
                    duration_seconds = LEAST(duration_seconds + VALUES(duration_seconds), 86400),
                    first_read_at = COALESCE(first_read_at, VALUES(first_read_at))
                """, studentId, materialId, readAt, bounded, readAt);
    }

    @Override
    public Optional<LearningRecord> findLearningRecord(String studentId, String materialId) {
        return jdbc.query("SELECT * FROM learning_record WHERE student_id = ? AND material_id = ?", LEARNING_RECORD, studentId, materialId).stream().findFirst();
    }

    @Override
    public PageResult<Question> findQuestions(String classId, String pointId, int page, int size) {
        return JdbcRows.page(jdbc, QUESTION,
                "teaching_question_current WHERE class_id = ? AND status <> 'REMOVED' AND (? IS NULL OR JSON_CONTAINS(point_ids, JSON_QUOTE(?)))",
                "question_id", page, size, classId, pointId, pointId);
    }

    @Override
    public String saveAnswer(AnswerRecord answer, String requestId) {
        if (requestId == null || requestId.isBlank()) throw new IllegalArgumentException("作答请求标识不能为空");
        String id = JdbcRows.id(answer.answerId());
        try {
            jdbc.update("""
                INSERT INTO exercise_answer (answer_id, exercise_id, student_id, question_id, answer, submitted_at, score, status, feedback, teacher_id, request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                    id,
                    answer.exerciseId(),
                    answer.studentId(),
                    answer.questionId(),
                    answer.answer(),
                    answer.submittedAt(),
                    answer.score(),
                    answer.status(),
                    answer.feedback(),
                    answer.teacherId(),
                    requestId);
            return id;
        } catch (DuplicateKeyException duplicate) {
            return jdbc.queryForList("SELECT answer_id FROM exercise_answer WHERE student_id=? AND request_id=? FOR SHARE",
                    String.class, answer.studentId(), requestId).stream().findFirst()
                    .orElseThrow(() -> new DataConflictException("作答标识重复"));
        }
    }

    @Override
    public void saveAnswerDraft(AnswerRecord draft) {
        jdbc.update("""
            INSERT INTO answer_draft (answer_id, exercise_id, student_id, question_id, answer, submitted_at, score, status, feedback, teacher_id)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE answer_id = VALUES(answer_id),
                                    question_id = VALUES(question_id),
                                    answer = VALUES(answer),
                                    submitted_at = VALUES(submitted_at),
                                    score = VALUES(score),
                                    status = VALUES(status),
                                    feedback = VALUES(feedback),
                                    teacher_id = VALUES(teacher_id)
            """,
                draft.answerId(),
                draft.exerciseId(),
                draft.studentId(),
                draft.questionId(),
                draft.answer(),
                draft.submittedAt(),
                draft.score(),
                draft.status(),
                draft.feedback(),
                draft.teacherId());
    }

    @Override
    public Optional<AnswerRecord> findAnswerDraft(String studentId, String exerciseId) {
        return jdbc.query("SELECT * FROM answer_draft WHERE student_id=? AND exercise_id=?", ANSWER_RECORD, studentId, exerciseId).stream().findFirst();
    }

    @Override
    public void deleteAnswerDraft(String studentId, String exerciseId) {
        jdbc.update("DELETE FROM answer_draft WHERE student_id=? AND exercise_id=?", studentId, exerciseId);
    }

    @Override
    public Optional<AnswerRecord> findAnswer(String answerId) {
        return jdbc.query("SELECT * FROM exercise_answer WHERE answer_id=?", ANSWER_RECORD, answerId).stream().findFirst();
    }

    @Override
    public Optional<AnswerRecord> findAnswerByRequest(String studentId, String requestId) {
        if (studentId == null || requestId == null || requestId.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query("SELECT * FROM exercise_answer WHERE student_id=? AND request_id=?",
                ANSWER_RECORD, studentId, requestId).stream().findFirst();
    }

    @Override
    public List<AnswerRecord> findAnswers(String studentId, String exerciseId) {
        return jdbc.query("""
                SELECT * FROM exercise_answer WHERE student_id=? AND (? IS NULL OR exercise_id=?)
                ORDER BY submitted_at DESC, answer_id
                """, ANSWER_RECORD, studentId, exerciseId, exerciseId);
    }

    @Override
    public void saveAnswerItems(String answerId, List<AnswerItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        for (AnswerItem item : items) {
            jdbc.update("""
                    INSERT INTO exercise_answer_item (item_id, answer_id, question_id, answer, score, differences,
                                                      question_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE answer=VALUES(answer), score=VALUES(score),
                        differences=VALUES(differences), question_version=VALUES(question_version)
                    """,
                    JdbcRows.id(item.itemId()),
                    answerId,
                    item.questionId(),
                    item.answer(),
                    item.score(),
                    JsonLists.encode(item.differences() == null ? List.of() : item.differences()),
                    item.questionVersion());
        }
    }

    @Override
    public List<AnswerItem> findAnswerItems(String answerId) {
        return jdbc.query("""
                SELECT * FROM exercise_answer_item WHERE answer_id=? ORDER BY question_id
                """, ANSWER_ITEM, answerId);
    }

    @Override
    public List<PointScoreRow> findPointScoreRows(String studentId, String classId, String exerciseId,
            LocalDateTime from, LocalDateTime to) {
        return jdbc.query("""
                SELECT p.point_id, a.student_id, a.answer_id, i.score, a.status, a.submitted_at
                FROM exercise_answer_item i
                JOIN exercise_answer a ON a.answer_id=i.answer_id
                JOIN exercise e ON e.exercise_id=a.exercise_id
                JOIN teaching_question_version q
                  ON q.question_id=i.question_id AND q.version=i.question_version
                JOIN JSON_TABLE(q.point_ids, '$[*]' COLUMNS(point_id VARCHAR(64) PATH '$')) p
                WHERE (? IS NULL OR a.student_id=?)
                  AND (? IS NULL OR e.class_id=?)
                  AND (? IS NULL OR e.exercise_id=?)
                  AND (? IS NULL OR a.submitted_at>=?)
                  AND (? IS NULL OR a.submitted_at<=?)
                ORDER BY a.submitted_at, i.item_id
                """, POINT_SCORE_ROW, studentId, studentId, classId, classId,
                exerciseId, exerciseId, from, from, to, to);
    }

    @Override
    public void saveAnswerTiming(AnswerTiming timing) {
        jdbc.update("""
                INSERT INTO answer_timing (answer_id, started_at, completed_at, duration_seconds)
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE started_at=VALUES(started_at),
                    completed_at=VALUES(completed_at), duration_seconds=VALUES(duration_seconds)
                """, timing.answerId(), timing.startedAt(), timing.completedAt(), timing.durationSeconds());
    }

    @Override
    public Optional<AnswerTiming> findAnswerTiming(String answerId) {
        return jdbc.query("SELECT * FROM answer_timing WHERE answer_id=?", ANSWER_TIMING, answerId)
                .stream().findFirst();
    }

    @Override
    public void updateAnswerStatus(String answerId, String status, String feedback, String teacherId, LocalDateTime time) {
        jdbc.update("UPDATE exercise_answer SET status=?, feedback=?, teacher_id=?, feedback_at=? WHERE answer_id=?",
                status, feedback, teacherId, time, answerId);
    }

    @Override
    public void updateAnswerScore(String answerId, double score) {
        jdbc.update("UPDATE exercise_answer SET score=? WHERE answer_id=?", score, answerId);
    }

    @Override
    public void updateAnswerItemScore(String answerId, String questionId, double score) {
        jdbc.update("""
                UPDATE exercise_answer_item SET score=? WHERE answer_id=? AND question_id=?
                """, score, answerId, questionId);
    }

    @Override
    public void saveDifference(String answerId, List<DifferenceItem> items) {
        jdbc.update("UPDATE exercise_answer SET differences=? WHERE answer_id=?", JsonLists.encode(items), answerId);
    }

    @Override
    public List<DifferenceItem> findDifferences(String answerId, String questionId) {
        return jdbc.query("""
                SELECT differences FROM exercise_answer WHERE answer_id=? AND differences IS NOT NULL
                  AND (? IS NULL OR question_id=?)
                """, (rs, index) -> JsonLists.decode(rs.getString(1), DIFFERENCES), answerId, questionId, questionId)
                .stream().findFirst().orElseGet(List::of);
    }

    @Override
    public void saveTeacherFeedback(String answerId, String teacherId, String content, LocalDateTime time) {
        jdbc.update("""
                INSERT INTO teacher_feedback(answer_id, teacher_id, content, created_at) VALUES (?,?,?,?)
                ON DUPLICATE KEY UPDATE teacher_id=VALUES(teacher_id), content=VALUES(content), created_at=VALUES(created_at)
                """, answerId, teacherId, content, time);
    }

    @Override
    public Optional<TeacherFeedback> findTeacherFeedback(String answerId) {
        return jdbc.query("SELECT * FROM teacher_feedback WHERE answer_id=?", TEACHER_FEEDBACK, answerId).stream().findFirst();
    }

    @Override
    public LearningStat findLearningStat(String studentId, String classId, String pointId, String exerciseId, LocalDateTime from, LocalDateTime to) {
        return jdbc.query("""
                SELECT COUNT(*) OVER () AS attempts, MAX(a.score) OVER () AS best, a.score, a.status
                FROM exercise_answer a JOIN exercise e ON e.exercise_id=a.exercise_id
                WHERE (? IS NULL OR a.student_id=?) AND (? IS NULL OR e.class_id=?)
                  AND e.status IN ('PUBLISHED', '已发布')
                  AND (a.status IN ('SUBMITTED', 'GRADED') OR a.status IN ('已提交', '已批改'))
                  AND (? IS NULL OR e.exercise_id=?) AND (? IS NULL OR a.submitted_at>=?) AND (? IS NULL OR a.submitted_at<=?)
                  AND (? IS NULL
                       OR EXISTS (SELECT 1 FROM exercise_answer_item i
                                  JOIN teaching_question_version q
                                    ON q.question_id=i.question_id AND q.version=i.question_version
                                  WHERE i.answer_id=a.answer_id
                                    AND JSON_CONTAINS(q.point_ids, JSON_QUOTE(?)))
                       OR (NOT EXISTS (SELECT 1 FROM exercise_answer_item i2 WHERE i2.answer_id=a.answer_id)
                           AND EXISTS (SELECT 1 FROM exercise_question eq
                                       JOIN teaching_question_version q2
                                         ON q2.question_id=eq.question_id
                                        AND q2.version=eq.question_version
                                       WHERE eq.exercise_id=e.exercise_id
                                         AND JSON_CONTAINS(q2.point_ids, JSON_QUOTE(?))
                                         AND (q2.question_id=a.question_id OR a.question_id IS NULL))))
                ORDER BY a.submitted_at DESC, a.answer_id LIMIT 1
                """, (rs, index) -> new LearningStat(rs.getInt("attempts"), rs.getDouble("best"),
                rs.getDouble("score"), rs.getString("status")), studentId, studentId, classId, classId,
                exerciseId, exerciseId, from, from, to, to, pointId, pointId, pointId).stream()
                .findFirst().orElse(new LearningStat(0, 0, 0, "未开始"));
    }

    @Override
    public void saveWeakThreshold(String classId, int threshold) {
        jdbc.update("INSERT INTO weak_threshold(class_id,threshold_value) VALUES (?,?) ON DUPLICATE KEY UPDATE threshold_value=?",
                classId, threshold, threshold);
    }

    @Override
    public Optional<Integer> findWeakThreshold(String classId) {
        return Optional.of(jdbc.queryForList("SELECT threshold_value FROM weak_threshold WHERE class_id=?",
                Integer.class, classId).stream().findFirst().orElse(60));
    }
}
