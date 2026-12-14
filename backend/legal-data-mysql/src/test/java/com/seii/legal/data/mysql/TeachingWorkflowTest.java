package com.seii.legal.data.mysql;

import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.DifferenceItem;
import com.seii.legal.data.entity.Exercise;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.LearningRecord;
import com.seii.legal.data.entity.LearningStat;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.TeachingRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "LEGAL_TEST_JDBC_URL", matches = ".+")
class TeachingWorkflowTest {
    private final TeachingRepository teaching = new JdbcTeachingRepository(new JdbcTemplate(MysqlTestSchema.source()));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);

    @Test
    void catalogEditsPreserveQuestionHistoryAndRemoveOnlyDeletedPointLinks() {
        var point = new KnowledgePoint(null, "事实", null, null, "法律", "teacher", NOW, "简单");
        String id = teaching.saveKnowledgePoint(point);
        assertThrows(DataConflictException.class, () -> teaching.saveKnowledgePoint(point));
        assertEquals(id, teaching.findKnowledgePoints("teacher", "法律", 1, 5).records().get(0).pointId());
        assertEquals("事实", teaching.findKnowledgePoint(id).orElseThrow().name());
        assertEquals("简单", teaching.findKnowledgePoint(id).orElseThrow().difficulty());
        String mat = teaching.saveMaterial(new LearningMaterial(null, "案例", "正文", List.of(id), null, "class",
                "DRAFT", "teacher", NOW, "讲义", "g1", null));
        teaching.updateMaterialStatus(mat, "PUBLISHED", "teacher", NOW);
        assertEquals(1, teaching.findMaterials("class", "PUBLISHED", 1, 2).total());
        var reading = new LearningRecord("student", mat, NOW, 15);
        teaching.saveLearningRecord(reading);
        assertEquals(reading, teaching.findLearningRecord("student", mat).orElseThrow());
        String question = teaching.saveQuestion(new Question(null, "class", "teacher", "CHOICE", "题干", null, "简单",
                List.of(id), "标准", List.of("A", "B"), "A", "guide", 1, "PUBLISHED"));
        teaching.saveQuestion(new Question(question, "class", "teacher", "CHOICE", "题干2", null, "简单",
                List.of(id), "旧标准", List.of("A", "B"), "A", "guide", 2, "PUBLISHED"));
        // 同一版本重复保存不覆盖已发布版本
        teaching.saveQuestion(new Question(question, "class", "teacher", "CHOICE", "题干X", null, "简单",
                List.of(id), "覆盖", List.of("A", "B"), "A", "guide", 1, "PUBLISHED"));
        assertEquals("标准", teaching.findQuestionVersion(question, 1).orElseThrow().standardJson());
        assertEquals(2, teaching.findQuestion(question).orElseThrow().version());
        assertEquals(1, teaching.findQuestions("class", id, 1, 5).total());
        teaching.deleteKnowledgePoint(id);
        assertTrue(teaching.findKnowledgePoint(id).isEmpty());
        assertEquals(List.of(), teaching.findMaterial(mat).orElseThrow().pointIds());
        assertEquals(List.of(), teaching.findQuestion(question).orElseThrow().pointIds());
        assertThrows(DataConflictException.class, () -> teaching.saveMaterial(
                new LearningMaterial(null, "旧页面", "正文", List.of(id), null, "class", "DRAFT", "teacher", NOW,
                        null, null, null)));
    }

    @Test
    void submissionReplayDraftFeedbackAndStatistics() {
        String q = teaching.saveQuestion(new Question(null, "class2", "teacher", "CHOICE", "题干", null, "简单",
                List.of(), "标准", List.of("A", "B"), "A", "g1", 1, "PUBLISHED"));
        String exercise = teaching.saveExercise(new Exercise(null, "class2", "teacher", "练习", List.of(q), NOW,
                "DRAFT", NOW, "说明", true, "g1", null));
        teaching.updateExerciseStatus(exercise, "PUBLISHED", "teacher", NOW);
        assertEquals("PUBLISHED", teaching.findExercise(exercise).orElseThrow().status());
        assertEquals("说明", teaching.findExercise(exercise).orElseThrow().description());
        assertTrue(teaching.findExercise(exercise).orElseThrow().allowRedo());
        assertEquals("g1", teaching.findExercise(exercise).orElseThrow().guideVersion());
        assertEquals(exercise, teaching.findExercises("class2", null, 1, 1).records().get(0).exerciseId());
        var answer = new AnswerRecord(null, exercise, "student", q, "选 A", NOW, 88, "SUBMITTED", null, null);
        teaching.saveAnswerDraft(answer);
        teaching.saveAnswerDraft(answer);
        assertEquals(answer, teaching.findAnswerDraft("student", exercise).orElseThrow());
        String id = teaching.saveAnswer(answer, "retry");
        assertEquals(id, teaching.saveAnswer(answer, "retry"));
        teaching.deleteAnswerDraft("student", exercise);
        assertTrue(teaching.findAnswerDraft("student", exercise).isEmpty());
        teaching.updateAnswerStatus(id, "REVIEWED", "建议", "teacher", NOW);
        teaching.updateAnswerScore(id, 90);
        assertEquals(90, teaching.findAnswer(id).orElseThrow().score());
        assertEquals(1, teaching.findAnswers("student", null).size());
        List<DifferenceItem> diff = List.of(new DifferenceItem("标签", "段1", "A", "B", "说明"));
        teaching.saveDifference(id, diff);
        assertEquals(diff, teaching.findDifferences(id, "q"));
        assertTrue(teaching.findDifferences(id, "other").isEmpty());
        teaching.saveTeacherFeedback(id, "teacher", "建议", NOW);
        assertEquals("建议", teaching.findTeacherFeedback(id).orElseThrow().content());
        assertEquals(new LearningStat(1, 90, 90, "REVIEWED"),
                teaching.findLearningStat("student", "class2", null, exercise, NOW, NOW));
        assertEquals(0, teaching.findLearningStat("student", "other", null, null, null, null).practiceCount());
        assertEquals(60, teaching.findWeakThreshold("class2").orElseThrow());
        teaching.saveWeakThreshold("class2", 75);
        assertEquals(75, teaching.findWeakThreshold("class2").orElseThrow());
    }
}
