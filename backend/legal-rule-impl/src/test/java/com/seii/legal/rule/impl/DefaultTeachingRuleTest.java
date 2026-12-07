package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.entity.QuestionVersion;
import com.seii.legal.rule.teaching.TeachingRule;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultTeachingRuleTest {

    private final DefaultTeachingRule rule = new DefaultTeachingRule();

    @Test
    void objectiveQuestionsUseFullOrZeroScore() {
        assertEquals(100.0, rule.score("A", "A", "单选题").total(), 0.0001);
        assertEquals(0.0, rule.score("B", "A", "单选题").total(), 0.0001);
        assertEquals(100.0, rule.score("正确", "对", "判断题").total(), 0.0001);
        assertEquals(0.0, rule.score("错误", "正确", "判断题").total(), 0.0001);
    }

    @Test
    void multipleChoiceGivesFullPartialOrZeroScore() {
        assertEquals(100.0, rule.score("A,B", "[\"A\",\"B\"]", "多选题").total(), 0.0001);
        assertEquals(50.0, rule.score("A", "A,B", "多选题").total(), 0.0001);
        assertEquals(0.0, rule.score("A,C", "A,B", "多选题").total(), 0.0001);
    }

    @Test
    void cutQuestionScoresByCutAgreement() {
        TeachingRule.Score score = rule.score("10,20", "10,20,30", "切割题");

        assertEquals(80.0, score.total(), 0.0001);
        assertFalse(score.differenceItems().isEmpty());
    }

    @Test
    void elementQuestionUsesFortySixtyWeights() {
        String standard = "{\"cut\":[\"10\",\"20\"],\"element\":[\"e1\",\"e2\"]}";
        String answer = "{\"cut\":[\"10\",\"20\"],\"element\":[\"e1\",\"e3\"]}";

        assertEquals(70.0, rule.score(answer, standard, "要素标注题").total(), 0.0001);
    }

    @Test
    void relationQuestionUsesThirtyThirtyFortyWeights() {
        String standard = "{\"cut\":[\"10\"],\"element\":[\"e1\"],\"relation\":[\"S(P1,P2)\"]}";
        String answer = "{\"cut\":[\"10\"],\"element\":[\"e1\"],\"relation\":[\"S(P2,P1)\"]}";

        assertEquals(60.0, rule.score(answer, standard, "关系标注题").total(), 0.0001);
    }

    @Test
    void compositeQuestionUsesAllFourWeights() {
        String standard = "{\"cut\":[\"10\"],\"element\":[\"e1\"],\"relation\":[\"S(P1,P2)\"],"
                + "\"diagram\":[\"D1\",\"D2\"]}";
        String answer = "{\"cut\":[\"10\"],\"element\":[\"e1\"],\"relation\":[\"S(P1,P2)\"],"
                + "\"diagram\":[\"D1\"]}";

        assertEquals(95.0, rule.score(answer, standard, "综合标注题").total(), 0.0001);
    }

    @Test
    void emptyAnswerScoresZero() {
        assertEquals(0.0, rule.score("", "10,20", "切割题").total(), 0.0001);
        assertEquals(0.0, rule.score(null, "A", "单选题").total(), 0.0001);
    }

    @Test
    void averageRoundsToOneDecimalAndTreatsNullAsZero() {
        assertEquals(85.0, rule.average(List.of(80.0, 90.0)), 0.0001);
        assertEquals(57.0, rule.average(java.util.Arrays.asList(80.0, null, 91.0)), 0.0001);
        assertEquals(0.0, rule.average(List.of()), 0.0001);
    }

    @Test
    void completionFollowsRecordStatus() {
        assertEquals("未开始", rule.completion(List.of()));
        assertEquals("学习中", rule.completion(List.of(answer("DRAFT", 0.0, LocalDateTime.now()))));
        assertEquals("已提交", rule.completion(List.of(answer("已提交", 80.0, LocalDateTime.now()))));
        assertEquals("已批改", rule.completion(List.of(
                answer("已提交", 80.0, LocalDateTime.now()),
                answer("已批改", 90.0, LocalDateTime.now()))));
    }

    @Test
    void summarizeCreditsEachPointWithBestAndRecentScore() {
        LocalDateTime first = LocalDateTime.of(2026, 12, 1, 9, 0);
        List<AnswerRecord> answers = List.of(
                answer("已提交", 70.0, first),
                answer("已提交", 90.0, first.plusHours(1)),
                answer("DRAFT", 100.0, first.plusHours(2)));

        TeachingRule.KnowledgeStat stat = rule.summarize(answers, List.of("kp1", "kp2"));

        assertEquals(List.of("kp1", "kp2"), stat.pointIds());
        assertEquals(List.of(2, 2), stat.practiceCounts());
        assertEquals(List.of(90.0, 90.0), stat.bestScores());
        assertEquals(List.of(90.0, 90.0), stat.recentScores());
    }

    @Test
    void weakPointsDefaultToSixtyAndSortByScore() {
        TeachingRule.KnowledgeStat stat = new TeachingRule.KnowledgeStat(
                List.of("kp1", "kp2", "kp3", "kp4"),
                List.of(3, 3, 3, 3),
                List.of(80.0, 55.0, 60.0, 40.0),
                List.of(80.0, 55.0, 60.0, 40.0));

        assertEquals(List.of("kp4", "kp2"), rule.weakPoints(stat, 0));
        assertEquals(List.of("kp4"), rule.weakPoints(stat, 50));
    }

    @Test
    void targetedQuestionsKeepQuestionsRelatedToWeakPoints() {
        Question first = question("q1", List.of("kp1", "kp2"));
        Question second = question("q2", List.of("kp3"));
        Question third = question("q3", List.of("kp2"));

        assertEquals(List.of(first, third), rule.targetedQuestions(List.of("kp2"), List.of(first, second, third)));
        assertTrue(rule.targetedQuestions(List.of(), List.of(first)).isEmpty());
    }

    @Test
    void studyDurationSubtractsLeaveIntervals() {
        LocalDateTime first = LocalDateTime.of(2026, 12, 1, 9, 0);
        LocalDateTime last = first.plusHours(1);

        assertEquals(3600L, rule.studyDuration(first, last, List.of()));
        assertEquals(3000L, rule.studyDuration(first, last, List.of(
                first.plusMinutes(10), first.plusMinutes(20))));
        assertEquals(1800L, rule.studyDuration(first, last, List.of(
                first.plusMinutes(10), first.plusMinutes(20), first.plusMinutes(40))));
    }

    @Test
    void uniquePointNameRejectsDuplicatesAndBlanks() {
        KnowledgePoint point = new KnowledgePoint(
                "kp1", "支持关系", null, null, "关系类型", "t1", LocalDateTime.now(), "中");

        assertFalse(rule.uniquePointName(" 支持关系 ", List.of(point)));
        assertFalse(rule.uniquePointName(" ", List.of(point)));
        assertTrue(rule.uniquePointName("组合关系", List.of(point)));
    }

    @Test
    void materialPublishRequiresContentGuideAndClass() {
        LearningMaterial empty = new LearningMaterial(
                "m1", "标题", null, List.of(), null, null, "草稿", "t1",
                LocalDateTime.now(), "讲义", null, null);

        assertEquals(List.of("内容", "指南版本", "发布班级"),
                rule.checkMaterialPublish(empty, null, null));

        LearningMaterial complete = new LearningMaterial(
                "m1", "标题", "内容", List.of("kp1"), null, "c1", "草稿", "t1",
                LocalDateTime.now(), "讲义", "v1.2", null);
        assertTrue(rule.checkMaterialPublish(complete, "v1.2", "c1").isEmpty());
    }

    @Test
    void checkQuestionRequiresSectionsForAnnotationTypes() {
        QuestionVersion cutOnly = new QuestionVersion("q1", 1, "{\"cut\":[\"10\"]}", "v1.2", LocalDateTime.now());
        QuestionVersion noCut = new QuestionVersion("q1", 1, "{\"element\":[\"e1\"]}", "v1.2", LocalDateTime.now());

        assertTrue(rule.checkQuestion("切割题", cutOnly).isEmpty());
        assertEquals(List.of("标准切割"), rule.checkQuestion("要素标注题", noCut));
        assertTrue(rule.checkQuestion("多选题", new QuestionVersion(
                "q1", 1, "A", "v1.2", LocalDateTime.now())).contains("标准答案（至少两个正确选项）"));
    }

    @Test
    void nextVersionIncrementsCurrentVersion() {
        Question question = new Question("q1", "c1", "t1", "单选题", "题干", "doc1", "中",
                List.of("kp1"), "A", List.of("A", "B"), "A", "v1.2", 3, "PUBLISHED");
        assertEquals(4, rule.nextVersion(question));
        assertEquals(1, rule.nextVersion(null));
    }

    private AnswerRecord answer(String status, double score, LocalDateTime submittedAt) {
        return new AnswerRecord("a1", "e1", "s1", "q1", "{}", submittedAt, score, status, null, null);
    }

    private Question question(String id, List<String> pointIds) {
        return new Question(id, "c1", "t1", "单选题", "题干", "doc1", "中",
                pointIds, "A", List.of("A", "B"), "A", "v1.2", 1, "PUBLISHED");
    }
}
