package com.seii.legal.function.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.AnswerItem;
import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.DifferenceItem;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Exercise;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AdjudicationRepository;
import com.seii.legal.data.repository.AiRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.data.repository.TeachingRepository;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotatorFeedbackView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotationAnalyticsView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.FeedbackHint;
import com.seii.legal.function.dto.analytics.AnalyticsViews.KnowledgePointStat;
import com.seii.legal.function.dto.analytics.AnalyticsViews.Recommendation;
import com.seii.legal.function.dto.analytics.AnalyticsViews.TeachingAnalyticsView;
import com.seii.legal.function.support.AnnotationPayloadAdapter;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalBlock;
import com.seii.legal.rule.interval.IntervalCell;
import com.seii.legal.rule.interval.IntervalPairAgreement;
import com.seii.legal.rule.interval.IntervalResult;
import com.seii.legal.rule.interval.IntervalRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnalyticsAppServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 10, 0);

    private final SessionRepository sessions = mock(SessionRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final IdentityRule identities = mock(IdentityRule.class);
    private final TeachingRepository teaching = mock(TeachingRepository.class);
    private final TeachingAdminRepository teachingAdmin = mock(TeachingAdminRepository.class);
    private final TaskRepository tasks = mock(TaskRepository.class);
    private final AnnotationRepository annotations = mock(AnnotationRepository.class);
    private final AdjudicationRepository adjudications = mock(AdjudicationRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final AiRepository ai = mock(AiRepository.class);
    private final IntervalRule intervalRule = mock(IntervalRule.class);
    private final AnnotationPayloadAdapter payloadAdapter = new AnnotationPayloadAdapter(new ObjectMapper());
    private final AnalyticsAppService service = new AnalyticsAppService(
            sessions, accounts, identities, teaching, teachingAdmin, tasks, annotations,
            adjudications, documents, ai, intervalRule, payloadAdapter);

    AnalyticsAppServiceTest() {
        when(identities.isEnabled(any())).thenReturn(true);
        when(identities.hasRole(any(), any())).thenReturn(true);
        when(identities.resolveScope(any(), any(), any())).thenReturn(DataScope.OWN_CLASS);
    }

    // ------------------------------------------------------------------
    // 教学分析
    // ------------------------------------------------------------------

    @Test
    void teachingReturnsSafeEmptyDataAndUsesFirstClassWhenClassIdBlank() {
        stubAccounts(
                account("t1", "赵老师", IdentityType.TEACHER),
                account("s1", "张三", IdentityType.STUDENT));
        login("t1", IdentityType.TEACHER);
        TeachingClass teachingClass = new TeachingClass("c1", "LAW2501", "法学2501", "t1",
                "2026秋", NOW);
        when(teachingAdmin.findClasses(isNull(), eq("t1"), eq(1), anyInt()))
                .thenReturn(page(teachingClass));
        when(teachingAdmin.findClass("c1")).thenReturn(Optional.of(teachingClass));
        when(teachingAdmin.findClassMembers("c1")).thenReturn(List.of(
                new ClassMember("c1", "s1", "2026001", NOW, "ACTIVE")));
        when(teaching.findWeakThreshold("c1")).thenReturn(Optional.empty());
        when(teaching.findExercises(eq("c1"), isNull(), eq(1), anyInt())).thenReturn(page());
        when(teaching.findKnowledgePoints(eq("t1"), isNull(), eq(1), anyInt())).thenReturn(page());
        when(teaching.findQuestions(eq("c1"), isNull(), eq(1), anyInt())).thenReturn(page());

        AppResult<TeachingAnalyticsView> result = service.teaching("cred", null, null, null);

        assertTrue(result.success());
        TeachingAnalyticsView view = result.data();
        assertEquals("c1", view.classId());
        assertEquals("法学2501", view.className());
        assertEquals(60, view.threshold());
        assertEquals("", view.selectedStudentId());
        assertEquals(1, view.overview().studentCount());
        assertEquals(0, view.overview().exerciseCount());
        assertEquals(0, view.overview().submittedCount());
        assertEquals(0.0, view.overview().completionRate());
        assertNull(view.overview().averageScore());
        assertEquals(0, view.overview().weakPointCount());
        assertEquals(0, view.overview().weakStudentCount());
        assertTrue(view.byQuestionType().isEmpty());
        assertTrue(view.byKnowledgePoint().isEmpty());
        assertTrue(view.heatmap().points().isEmpty());
        assertEquals(1, view.heatmap().students().size());
        assertTrue(view.heatmap().students().get(0).masteries().isEmpty());
        assertTrue(view.trends().isEmpty());
        assertEquals(1, view.students().size());
        assertNull(view.students().get(0).averageScore());
        assertEquals("未开始", view.students().get(0).completion());
        assertTrue(view.recommendations().isEmpty());
        assertTrue(view.errorDistribution().isEmpty());
    }

    @Test
    void teachingAggregatesMasteryTrendsErrorsAndDiverseRecommendations() {
        stubAccounts(
                account("t1", "赵老师", IdentityType.TEACHER),
                account("s1", "张三", IdentityType.STUDENT),
                account("s2", "李四", IdentityType.STUDENT));
        login("t1", IdentityType.TEACHER);
        stubTeachingClass();
        Question q1 = question("q1", "单选", "单选题干", "易", List.of("kp1"));
        Question q2 = question("q2", "要素标注", "要素题干", "中", List.of("kp2"));
        Exercise e1 = exercise("e1", "练习1", NOW.minusDays(3));
        Exercise e2 = exercise("e2", "练习2", NOW.minusDays(1));
        when(teaching.findExercises(eq("c1"), isNull(), eq(1), anyInt()))
                .thenReturn(page(e1, e2));
        when(teaching.findExerciseQuestions("e1")).thenReturn(List.of(q1, q2));
        when(teaching.findExerciseQuestions("e2")).thenReturn(List.of(q1, q2));

        // 张三：练习1 较差（q1=40,q2=20），练习2 提升（q1=90,q2=30）；kp2 仍薄弱。
        AnswerRecord a11 = answer("a11", "e1", "s1", 30, "GRADED", "2026-12-15T10:00:00");
        AnswerRecord a12 = answer("a12", "e2", "s1", 60, "GRADED", "2026-12-17T10:00:00");
        AnswerRecord a21 = answer("a21", "e1", "s2", 60, "GRADED", "2026-12-15T10:10:00");
        AnswerRecord a22 = answer("a22", "e2", "s2", 67.5, "GRADED", "2026-12-17T10:10:00");
        when(teaching.findAnswers("s1", "e1")).thenReturn(List.of(a11));
        when(teaching.findAnswers("s1", "e2")).thenReturn(List.of(a12));
        when(teaching.findAnswers("s2", "e1")).thenReturn(List.of(a21));
        when(teaching.findAnswers("s2", "e2")).thenReturn(List.of(a22));
        when(teaching.findAnswerItems("a11")).thenReturn(List.of(
                item("a11", "q1", 40, List.of(new DifferenceItem("标签选择", "答案", "A", "B", "选项不一致"))),
                item("a11", "q2", 20, List.of(new DifferenceItem("要素", "要素", "SF", "GF", "要素一致度50%")))));
        when(teaching.findAnswerItems("a12")).thenReturn(List.of(
                item("a12", "q1", 90, List.of()),
                item("a12", "q2", 30, List.of(new DifferenceItem("要素", "要素", "SF", "GF", "要素一致度30%")))));
        when(teaching.findAnswerItems("a21")).thenReturn(List.of(
                item("a21", "q1", 70, List.of()),
                item("a21", "q2", 50, List.of())));
        when(teaching.findAnswerItems("a22")).thenReturn(List.of(
                item("a22", "q1", 80, List.of()),
                item("a22", "q2", 55, List.of())));

        List<Question> pool = new ArrayList<>();
        pool.add(q1);
        pool.add(q2);
        for (int index = 3; index <= 10; index++) {
            pool.add(question("q" + index, index % 2 == 0 ? "单选" : "多选",
                    "候选题干" + index, index % 3 == 0 ? "难" : "易",
                    List.of(index % 2 == 0 ? "kp2" : "kp1")));
        }
        when(teaching.findQuestions(eq("c1"), isNull(), eq(1), anyInt())).thenReturn(page(pool.toArray(Question[]::new)));

        AppResult<TeachingAnalyticsView> result = service.teaching("cred", "c1", "s1", null);

        assertTrue(result.success());
        TeachingAnalyticsView view = result.data();
        assertEquals("s1", view.selectedStudentId());
        assertEquals(1, view.overview().studentCount());
        assertEquals(2, view.overview().exerciseCount());
        assertEquals(2, view.overview().submittedCount());
        assertEquals(100.0, view.overview().completionRate());
        assertEquals(45.0, view.overview().averageScore());
        assertEquals(1, view.overview().weakPointCount());
        assertEquals(1, view.overview().weakStudentCount());

        QuestionTypeStatFinding typeFinding = findType(view, "单选");
        assertEquals(2, typeFinding.stat().answerCount());
        assertEquals(65.0, typeFinding.stat().averageScore());
        assertEquals(65.0, typeFinding.stat().scoreRate());
        assertEquals(2, findType(view, "要素").stat().answerCount());

        KnowledgePointStat kp1 = view.byKnowledgePoint().stream()
                .filter(point -> "kp1".equals(point.pointId())).findFirst().orElseThrow();
        assertEquals("命题要素", kp1.pointName());
        assertEquals("up", kp1.trend());
        assertTrue(kp1.trendDelta() > 2.0);
        KnowledgePointStat kp2 = view.byKnowledgePoint().stream()
                .filter(point -> "kp2".equals(point.pointId())).findFirst().orElseThrow();
        assertTrue(kp2.classMastery() < 60.0);
        assertEquals("up", kp2.trend());
        assertEquals(1, kp2.weakStudentCount());
        assertEquals(2, view.trends().size());
        assertEquals(List.of("练习1", "练习2"),
                view.trends().stream().filter(trend -> "kp1".equals(trend.pointId()))
                        .findFirst().orElseThrow().series().stream().map(point -> point.label()).toList());
        assertEquals(1, view.heatmap().students().size());
        assertEquals(2, view.heatmap().students().get(0).masteries().size());

        assertEquals(List.of("kp2"), view.students().get(0).weakPointIds());
        assertEquals(List.of("法律关系"), view.students().get(0).weakPointNames());
        assertEquals("已批改", view.students().get(0).completion());

        assertEquals(2, view.errorDistribution().size());
        assertEquals("要素", view.errorDistribution().get(0).label());
        assertEquals(2, view.errorDistribution().get(0).count());
        assertEquals("其他", view.errorDistribution().get(1).label());

        assertEquals(8, view.recommendations().size());
        Set<String> ids = view.recommendations().stream()
                .map(Recommendation::questionId).collect(Collectors.toSet());
        assertEquals(view.recommendations().size(), ids.size());
        Recommendation top = view.recommendations().get(0);
        assertTrue(top.reason().contains("掌握度偏低") || top.reason().contains("尚未练习"));
        assertTrue(top.reasonCodes().contains("weak_point"));
        assertTrue(top.reasonCodes().contains("unanswered"));
        assertTrue(view.recommendations().stream()
                .anyMatch(rec -> rec.reasonCodes().contains("similar_peers")
                        && rec.reason().contains("相似同学")));
        assertTrue(view.recommendations().stream()
                .anyMatch(rec -> rec.reasonCodes().contains("difficulty_fit")));
    }

    @Test
    void teachingTrendClassificationCoversDownAndInsufficient() {
        stubAccounts(
                account("t1", "赵老师", IdentityType.TEACHER),
                account("s1", "张三", IdentityType.STUDENT));
        login("t1", IdentityType.TEACHER);
        stubTeachingClass();
        Question downQuestion = question("q1", "单选", "下降题", "易", List.of("kp1"));
        Question singleQuestion = question("q2", "单选", "单次题", "中", List.of("kp2"));
        Exercise e1 = exercise("e1", "练习1", NOW.minusDays(2));
        Exercise e2 = exercise("e2", "练习2", NOW.minusDays(1));
        when(teaching.findExercises(eq("c1"), isNull(), eq(1), anyInt())).thenReturn(page(e1, e2));
        when(teaching.findExerciseQuestions("e1")).thenReturn(List.of(downQuestion, singleQuestion));
        when(teaching.findExerciseQuestions("e2")).thenReturn(List.of(downQuestion));
        AnswerRecord a1 = answer("a1", "e1", "s1", 90, "GRADED", "2026-12-16T10:00:00");
        AnswerRecord a2 = answer("a2", "e2", "s1", 20, "GRADED", "2026-12-17T10:00:00");
        when(teaching.findAnswers("s1", "e1")).thenReturn(List.of(a1));
        when(teaching.findAnswers("s1", "e2")).thenReturn(List.of(a2));
        when(teaching.findAnswerItems("a1")).thenReturn(List.of(
                item("a1", "q1", 100, List.of()),
                item("a1", "q2", 80, List.of())));
        when(teaching.findAnswerItems("a2")).thenReturn(List.of(item("a2", "q1", 20, List.of())));
        when(teaching.findQuestions(eq("c1"), isNull(), eq(1), anyInt())).thenReturn(page());
        when(teaching.findExerciseQuestions("e1")).thenReturn(List.of(downQuestion, singleQuestion));

        AppResult<TeachingAnalyticsView> result = service.teaching("cred", "c1", null, null);

        assertTrue(result.success());
        KnowledgePointStat down = result.data().byKnowledgePoint().stream()
                .filter(point -> "kp1".equals(point.pointId())).findFirst().orElseThrow();
        assertEquals("down", down.trend());
        assertTrue(down.trendDelta() < -2.0);
        KnowledgePointStat insufficient = result.data().byKnowledgePoint().stream()
                .filter(point -> "kp2".equals(point.pointId())).findFirst().orElseThrow();
        assertEquals("insufficient", insufficient.trend());
        assertEquals(0.0, insufficient.trendDelta());
        assertEquals(1, insufficient.attemptCount());
    }

    @Test
    void teachingRejectsNonTeacherAndForeignClass() {
        stubAccounts(account("s1", "张三", IdentityType.STUDENT));
        login("s1", IdentityType.STUDENT);
        AppResult<TeachingAnalyticsView> forbiddenIdentity = service.teaching("cred", null, null, null);
        assertFalse(forbiddenIdentity.success());
        assertEquals("只有教师可以访问教学功能", forbiddenIdentity.message());

        stubAccounts(account("t1", "赵老师", IdentityType.TEACHER));
        login("t1", IdentityType.TEACHER);
        TeachingClass otherClass = new TeachingClass("c9", "LAW2599", "别人的班", "t9",
                "2026秋", NOW);
        when(teachingAdmin.findClass("c9")).thenReturn(Optional.of(otherClass));
        AppResult<TeachingAnalyticsView> foreign = service.teaching("cred", "c9", null, null);
        assertFalse(foreign.success());
        assertEquals("只能查看自己班级的学习情况", foreign.message());
    }

    // ------------------------------------------------------------------
    // 标注质量分析
    // ------------------------------------------------------------------

    @Test
    void annotationAggregatesAgreementConflictsGraphAiAndPriorities() {
        Account arbiter = account("u-arb", "仲裁员", IdentityType.ARBITER);
        Account a1 = account("a1", "刘标注", IdentityType.ANNOTATOR);
        Account a2 = account("a2", "陈标注", IdentityType.ANNOTATOR);
        stubAccounts(arbiter, a1, a2);
        login("u-arb", IdentityType.ARBITER);

        AnnotationTask draft = task("t-draft", "u-arb", "u-arb", "草稿任务",
                TaskStatus.DRAFT, "d-draft");
        AnnotationTask withdrawn = task("t-withdrawn", "u-arb", "u-arb", "撤回任务",
                TaskStatus.WITHDRAWN, "d-withdrawn");
        AnnotationTask own = task("t1", "u-arb", "u-rev", "任务一",
                TaskStatus.STRUCTURED_PENDING, "d1");
        AnnotationTask other = task("t-other", "u-other", "u-other", "别人的任务",
                TaskStatus.STRUCTURED_PENDING, "d2");
        when(tasks.findAll(isNull(), eq(1), anyInt()))
                .thenReturn(page(draft, withdrawn, own, other));
        when(documents.findById("d1")).thenReturn(Optional.of(new Document(
                "d1", "文书一", "案号1", "判决书", "甲乙丙丁", null, "u-arb",
                NOW, "PUBLIC", SystemType.ANNOTATION, null, null)));
        when(documents.findById("d2")).thenReturn(Optional.of(new Document(
                "d2", "文书二", "案号2", "判决书", "戊己庚辛", null, "u-other",
                NOW, "PUBLIC", SystemType.ANNOTATION, null, null)));
        TaskRound round = new TaskRound("r1", "t1", "d1", RoundType.STRUCTURED, 1,
                "OPEN", NOW, null);
        when(tasks.findRounds("t1", "d1")).thenReturn(List.of(round));

        String a1Content = "{\"segments\":["
                + "{\"id\":\"P1\",\"start\":0,\"end\":2,\"type\":\"SF\"},"
                + "{\"id\":\"P2\",\"start\":2,\"end\":3,\"type\":\"GF\"}],"
                + "\"pieces\":[],"
                + "\"relations\":[{\"id\":\"R1\",\"type\":\"S\",\"members\":[\"P1\",\"P2\"]}],"
                + "\"diagram\":[{\"id\":\"dg1\",\"nodes\":[{\"id\":\"n1\"}],"
                + "\"relNodes\":[{\"id\":\"r1\"}],"
                + "\"edges\":[{\"from\":\"n1\",\"to\":\"r1\"}]}]}";
        String a2Content = "{\"segments\":["
                + "{\"id\":\"P1\",\"start\":0,\"end\":2,\"type\":\"SF\"},"
                + "{\"id\":\"P2\",\"start\":2,\"end\":3,\"type\":\"SM\"}],"
                + "\"pieces\":[],"
                + "\"relations\":[{\"id\":\"R1\",\"type\":\"A\",\"members\":[\"P1\",\"P2\"]}],"
                + "\"diagram\":[{\"id\":\"dg2\",\"nodes\":[{\"id\":\"n1\"},{\"id\":\"n2\"}],"
                + "\"relNodes\":[{\"id\":\"r1\"}],"
                + "\"edges\":[{\"from\":\"n1\",\"to\":\"r1\"},{\"from\":\"n2\",\"to\":\"r1\"}]}]}";
        when(annotations.findSubmissionsByRound("r1", null)).thenReturn(List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", a1Content),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", a2Content)));

        when(intervalRule.analyze(anyList(), anyString())).thenReturn(new IntervalResult(
                75.0, 25.0,
                List.of(new IntervalBlock(2, 3, "丙", List.of(
                        new IntervalCell("a1", "刘标注", "GF", true, 2, 3),
                        new IntervalCell("a2", "陈标注", "SM", true, 2, 3)))),
                List.of(new IntervalPairAgreement("a1", "a2", 75.0))));
        when(adjudications.findDecisionsByRound("r1")).thenReturn(List.of(decision("dec1", "t1", "d1",
                "r1", "i-2-3")));
        when(ai.findAnnotationActionUsage()).thenReturn(List.of(
                new AiRepository.AiActionUsage("TASK", "t1", "a1", "CUTTING_ANNOTATE", 2),
                new AiRepository.AiActionUsage("TASK", "t1", "a1", "RELATION_ANNOTATE", 1),
                new AiRepository.AiActionUsage("TASK", "t1", "a2", "CUTTING_ANNOTATE", 1),
                new AiRepository.AiActionUsage("TASK", "t1", "a1", "GUIDE_CONTEXT", 5),
                new AiRepository.AiActionUsage("TASK", "t-draft", "a1", "CUTTING_ANNOTATE", 4),
                new AiRepository.AiActionUsage("EXERCISE", "ex1", "a1", "CUTTING_ANNOTATE", 9)));

        AppResult<AnnotationAnalyticsView> result = service.annotation("cred", null);

        assertTrue(result.success());
        AnnotationAnalyticsView view = result.data();
        assertNotNull(view.generatedAt());
        assertEquals(1, view.overview().taskCount());
        assertEquals(1, view.overview().documentCount());
        assertEquals(2, view.overview().annotatorCount());
        assertEquals(2, view.overview().submissionCount());
        assertEquals(4, view.overview().aiActionCount());
        assertEquals(3, view.overview().conflictCount());
        assertEquals(1, view.overview().resolvedConflictCount());
        assertEquals(1, view.overview().reviewPriorityCount());

        assertTrue(view.aiUsage().available());
        assertEquals(4, view.aiUsage().totalActions());
        assertEquals(2, view.aiUsage().byAction().size());
        assertEquals("CUTTING_ANNOTATE", view.aiUsage().byAction().get(0).action());
        assertEquals("切分 AI 标注", view.aiUsage().byAction().get(0).label());
        assertEquals(3, view.aiUsage().byAction().get(0).count());
        assertEquals(2, view.aiUsage().byAction().get(0).annotatorCount());
        assertEquals(2, view.aiUsage().byAnnotator().size());
        assertEquals("刘标注", view.aiUsage().byAnnotator().get(0).name());
        assertEquals(3, view.aiUsage().byAnnotator().get(0).count());

        assertEquals(45.0, view.agreement().averageAgreement());
        assertEquals(3, view.agreement().byStage().size());
        assertEquals(75.0, stage(view, "ELEMENT").agreement());
        assertEquals(1, stage(view, "ELEMENT").conflictCount());
        assertEquals(0.0, stage(view, "RELATION").agreement());
        assertEquals(1, stage(view, "RELATION").conflictCount());
        assertEquals(60.0, stage(view, "DIAGRAM").agreement());
        assertEquals(1, stage(view, "DIAGRAM").conflictCount());

        assertEquals(3, view.conflictTypes().size());
        assertTrue(view.conflictTypes().stream().anyMatch(item ->
                "ELEMENT_MISMATCH".equals(item.type()) && "切分/要素类型不一致".equals(item.label()) && item.count() == 1));
        assertTrue(view.conflictTypes().stream().anyMatch(item ->
                "RELATION_JUDGMENT".equals(item.type()) && item.count() == 1));
        assertTrue(view.conflictTypes().stream().anyMatch(item ->
                "DIAGRAM_MISMATCH".equals(item.type()) && item.count() == 1));

        assertEquals(2, view.relationTypes().size());
        assertTrue(view.relationTypes().stream().anyMatch(item -> "S".equals(item.type())
                && "支持".equals(item.label()) && item.count() == 1));
        assertTrue(view.relationTypes().stream().anyMatch(item -> "A".equals(item.type())
                && "反对".equals(item.label()) && item.count() == 1));

        assertEquals(2, view.graphMetrics().submissionCount());
        assertEquals(2.5, view.graphMetrics().avgNodes());
        assertEquals(1.0, view.graphMetrics().avgRelations());
        assertEquals(1.5, view.graphMetrics().avgEdges());
        assertEquals(0, view.graphMetrics().isolatedNodes());
        assertEquals(1, view.graphMetrics().maxChainDepth());
        assertEquals(0.83, view.graphMetrics().density());
        assertEquals(50.0, view.graphMetrics().supportRatio());
        assertEquals(50.0, view.graphMetrics().attackRatio());
        assertEquals(0.0, view.graphMetrics().combinationRatio());
        assertEquals(0.0, view.graphMetrics().otherRatio());

        assertEquals(2, view.annotators().size());
        var a1Profile = view.annotators().stream()
                .filter(profile -> "a1".equals(profile.annotatorId())).findFirst().orElseThrow();
        assertEquals("刘标注", a1Profile.name());
        assertEquals(1, a1Profile.submissionCount());
        assertEquals(3, a1Profile.aiActionCount());
        assertEquals(1, a1Profile.relationCount());
        assertEquals(45.0, a1Profile.averageAgreement());

        assertEquals(1, view.reviewPriorities().size());
        var priority = view.reviewPriorities().get(0);
        assertEquals("t1", priority.taskId());
        assertEquals("任务一", priority.taskName());
        assertEquals("d1", priority.documentId());
        assertEquals("文书一", priority.documentTitle());
        assertEquals("HIGH", priority.riskLevel());
        assertEquals(2, priority.pendingConflicts());
        assertEquals(45.0, priority.averageAgreement());
        assertTrue(priority.reasons().contains("未决冲突 2 项"));
        assertTrue(priority.reasons().contains("关系分歧 1 项"));
        assertTrue(priority.reasons().contains("平均一致度偏低"));
    }

    @Test
    void annotationEnforcesRolesTaskScopeAndTaskPermission() {
        Account a1 = account("a1", "刘标注", IdentityType.ANNOTATOR);
        Account a2 = account("a2", "陈标注", IdentityType.ANNOTATOR);
        Account arbiter = account("u-arb", "仲裁员", IdentityType.ARBITER);
        Account manager = account("u-mgr", "任务管理员", IdentityType.TASK_MANAGER);
        stubAccounts(a1, a2, arbiter, manager);
        AnnotationTask own = task("t1", "u-arb", "u-arb", "任务一",
                TaskStatus.STRUCTURED_PENDING, "d1");
        AnnotationTask other = task("t-other", "u-other", "u-other", "别人的任务",
                TaskStatus.STRUCTURED_PENDING, "d2");
        AnnotationTask draft = task("t-draft", "u-mgr", "u-mgr", "草稿任务",
                TaskStatus.DRAFT, "d3");
        when(tasks.findAll(isNull(), eq(1), anyInt())).thenReturn(page(own, other, draft));
        when(tasks.findById("t1")).thenReturn(Optional.of(own));
        when(tasks.findById("t-other")).thenReturn(Optional.of(other));
        when(tasks.findById("t-draft")).thenReturn(Optional.of(draft));
        when(documents.findById(anyString())).thenReturn(Optional.empty());
        when(tasks.findRounds(anyString(), anyString())).thenReturn(List.of());
        when(ai.findAnnotationActionUsage()).thenReturn(List.of());

        login("a1", IdentityType.ANNOTATOR);
        AppResult<AnnotationAnalyticsView> forbiddenRole = service.annotation("cred", "t1");
        assertFalse(forbiddenRole.success());
        assertEquals("无权查看标注质量分析", forbiddenRole.message());

        login("u-arb", IdentityType.ARBITER);
        AppResult<AnnotationAnalyticsView> foreignTask = service.annotation("cred", "t-other");
        assertFalse(foreignTask.success());
        assertEquals("只能查看自己参与仲裁的任务", foreignTask.message());

        AppResult<AnnotationAnalyticsView> ownTask = service.annotation("cred", "t1");
        assertTrue(ownTask.success());
        assertEquals(1, ownTask.data().overview().taskCount());
        assertEquals(0, ownTask.data().overview().submissionCount());

        AppResult<AnnotationAnalyticsView> arbiterAll = service.annotation("cred", null);
        assertTrue(arbiterAll.success());
        assertEquals(1, arbiterAll.data().overview().taskCount());

        login("u-mgr", IdentityType.TASK_MANAGER);
        AppResult<AnnotationAnalyticsView> draftTask = service.annotation("cred", "t-draft");
        assertFalse(draftTask.success());
        assertEquals("任务不存在或已撤回", draftTask.message());

        AppResult<AnnotationAnalyticsView> managerAll = service.annotation("cred", null);
        assertTrue(managerAll.success());
        assertEquals(2, managerAll.data().overview().taskCount());
    }

    // ------------------------------------------------------------------
    // 标注员个人反馈
    // ------------------------------------------------------------------

    @Test
    void annotationMeBuildsPersonalOverviewAiRelationTypesAndHints() {
        stubAccounts(account("u3", "刘标注", IdentityType.ANNOTATOR));
        login("u3", IdentityType.ANNOTATOR);
        AnnotationTask task = new AnnotationTask("t1", SystemType.ANNOTATION, "任务一", "说明",
                NOW.plusDays(1), "v1", "d1", List.of("u3"), "u-arb", TaskStatus.STRUCTURED_PENDING,
                true, "u-mgr", NOW.minusDays(1), null, TaskWorkflow.full(), "u-arb");
        when(tasks.findAll(isNull(), eq(1), anyInt())).thenReturn(page(task));
        when(documents.findById("d1")).thenReturn(Optional.of(new Document(
                "d1", "文书一", "案号1", "判决书", "甲乙丙丁", null, "u-mgr",
                NOW, "PUBLIC", SystemType.ANNOTATION, null, null)));
        TaskRound cuttingRound = new TaskRound("r0", "t1", "d1", RoundType.CUTTING, 1,
                "CLOSED", NOW.minusDays(2), NOW.minusDays(2));
        TaskRound structuredRound = new TaskRound("r1", "t1", "d1", RoundType.STRUCTURED, 1,
                "OPEN", NOW.minusDays(1), null);
        when(tasks.findRounds("t1", "d1")).thenReturn(List.of(cuttingRound, structuredRound));
        when(annotations.findSubmissionsByRound("r0", "u3")).thenReturn(List.of(
                submission("s0", "t1", "d1", RoundType.CUTTING, "r0", "u3",
                        "{\"segments\":[{\"id\":\"P1\",\"start\":0,\"end\":2,\"type\":\"\"}],"
                                + "\"pieces\":[],\"relations\":[],\"diagram\":[]}",
                        NOW.minusDays(2))));
        String relationContent = "{\"segments\":[{\"id\":\"P1\",\"start\":0,\"end\":2,\"type\":\"SF\"},"
                + "{\"id\":\"P2\",\"start\":2,\"end\":4,\"type\":\"GF\"}],"
                + "\"pieces\":[],"
                + "\"relations\":["
                + "{\"id\":\"R1\",\"type\":\"S\",\"members\":[\"P1\",\"P2\"]},"
                + "{\"id\":\"R2\",\"type\":\"S\",\"members\":[\"P1\",\"P2\"]},"
                + "{\"id\":\"R3\",\"type\":\"S\",\"members\":[\"P1\",\"P2\"]},"
                + "{\"id\":\"R4\",\"type\":\"S\",\"members\":[\"P1\",\"P2\"]}],"
                + "\"diagram\":[{\"id\":\"dg1\",\"nodes\":[{\"id\":\"n1\"}],\"edges\":[]}]}";
        when(annotations.findSubmissionsByRound("r1", "u3")).thenReturn(List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "u3",
                        relationContent, NOW.minusDays(1))));
        when(ai.findAnnotationActionUsage()).thenReturn(List.of(
                new AiRepository.AiActionUsage("TASK", "t1", "u3", "CUTTING_ANNOTATE", 4),
                new AiRepository.AiActionUsage("TASK", "t1", "other", "CUTTING_ANNOTATE", 9),
                new AiRepository.AiActionUsage("TASK", "t1", "u3", "GUIDE_CONTEXT", 2)));

        AppResult<AnnotatorFeedbackView> result = service.annotationMe("cred");

        assertTrue(result.success());
        AnnotatorFeedbackView view = result.data();
        assertEquals("u3", view.annotatorId());
        assertEquals("刘标注", view.name());
        assertEquals(1, view.overview().taskCount());
        assertEquals(1, view.overview().documentCount());
        assertEquals(2, view.overview().submissionCount());
        assertEquals(4, view.overview().aiActionCount());
        assertEquals(4, view.overview().relationCount());
        assertEquals(1, view.overview().diagramCount());
        assertEquals(1, view.aiByAction().size());
        assertEquals("切分 AI 标注", view.aiByAction().get(0).label());
        assertEquals(4, view.aiByAction().get(0).count());
        assertEquals(1, view.relationTypes().size());
        assertEquals("S", view.relationTypes().get(0).type());
        assertEquals("支持", view.relationTypes().get(0).label());
        assertEquals(4, view.relationTypes().get(0).count());
        assertEquals(2, view.recentSubmissions().size());
        assertEquals("结构化轮", view.recentSubmissions().get(0).roundLabel());
        assertEquals(4, view.recentSubmissions().get(0).relationCount());
        assertEquals("切分轮", view.recentSubmissions().get(1).roundLabel());
        assertEquals(0, view.recentSubmissions().get(1).relationCount());
        assertEquals("文书一", view.recentSubmissions().get(0).documentTitle());
        assertTrue(hintTitles(view).contains("AI 使用"));
        assertTrue(hintTitles(view).contains("关系标注"));
        assertTrue(view.feedbackHints().stream().anyMatch(hint -> "关系标注".equals(hint.title())
                && "支持关系占比较高，建议同时检查反对/组合关系是否完整".equals(hint.description())
                && "info".equals(hint.level())));
        assertTrue(view.feedbackHints().stream().anyMatch(hint -> "success".equals(hint.level())));
    }

    @Test
    void annotationMeReturnsNoDataHintAndRejectsOtherRoles() {
        stubAccounts(account("u3", "刘标注", IdentityType.ANNOTATOR));
        login("u3", IdentityType.ANNOTATOR);
        when(tasks.findAll(isNull(), eq(1), anyInt())).thenReturn(page());
        when(ai.findAnnotationActionUsage()).thenReturn(List.of());

        AppResult<AnnotatorFeedbackView> empty = service.annotationMe("cred");
        assertTrue(empty.success());
        assertEquals(0, empty.data().overview().submissionCount());
        assertEquals(0, empty.data().overview().aiActionCount());
        assertTrue(empty.data().recentSubmissions().isEmpty());
        assertEquals(1, empty.data().feedbackHints().size());
        assertEquals("暂无标注记录", empty.data().feedbackHints().get(0).title());
        assertEquals("info", empty.data().feedbackHints().get(0).level());

        stubAccounts(account("u9", "仲裁员", IdentityType.ARBITER));
        login("u9", IdentityType.ARBITER);
        AppResult<AnnotatorFeedbackView> forbidden = service.annotationMe("cred");
        assertFalse(forbidden.success());
        assertEquals("只有标注员可以查看个人反馈", forbidden.message());
    }

    @Test
    void annotationMeWarnsWhenRecentStructuredRelationsAreSparse() {
        stubAccounts(account("u3", "刘标注", IdentityType.ANNOTATOR));
        login("u3", IdentityType.ANNOTATOR);
        AnnotationTask task = new AnnotationTask("t1", SystemType.ANNOTATION, "任务一", "说明",
                NOW.plusDays(1), "v1", "d1", List.of("u3"), "u-arb", TaskStatus.STRUCTURED_PENDING,
                true, "u-mgr", NOW.minusDays(1), null, TaskWorkflow.full(), "u-arb");
        when(tasks.findAll(isNull(), eq(1), anyInt())).thenReturn(page(task));
        when(documents.findById("d1")).thenReturn(Optional.empty());
        TaskRound structuredRound = new TaskRound("r1", "t1", "d1", RoundType.STRUCTURED, 1,
                "OPEN", NOW.minusDays(1), null);
        when(tasks.findRounds("t1", "d1")).thenReturn(List.of(structuredRound));
        String sparseContent = "{\"segments\":[],\"pieces\":[],"
                + "\"relations\":[{\"id\":\"R1\",\"type\":\"S\",\"members\":[\"P1\",\"P2\"]}],"
                + "\"diagram\":[]}";
        when(annotations.findSubmissionsByRound("r1", "u3")).thenReturn(List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "u3",
                        sparseContent, NOW.minusDays(1))));
        when(ai.findAnnotationActionUsage()).thenReturn(List.of());

        AppResult<AnnotatorFeedbackView> result = service.annotationMe("cred");

        assertTrue(result.success());
        assertTrue(result.data().feedbackHints().stream().anyMatch(hint ->
                "近期提交关系数偏少".equals(hint.title()) && "warning".equals(hint.level())));
        assertFalse(result.data().feedbackHints().stream().anyMatch(hint ->
                "success".equals(hint.level())));
    }

    // ------------------------------------------------------------------
    // 测试夹具
    // ------------------------------------------------------------------

    private void stubTeachingClass() {
        TeachingClass teachingClass = new TeachingClass("c1", "LAW2501", "法学2501", "t1",
                "2026秋", NOW);
        when(teachingAdmin.findClasses(isNull(), eq("t1"), eq(1), anyInt()))
                .thenReturn(page(teachingClass));
        when(teachingAdmin.findClass("c1")).thenReturn(Optional.of(teachingClass));
        when(teachingAdmin.findClassMembers("c1")).thenReturn(List.of(
                new ClassMember("c1", "s1", "2026001", NOW, "ACTIVE"),
                new ClassMember("c1", "s2", "2026002", NOW, "ACTIVE")));
        when(teaching.findWeakThreshold("c1")).thenReturn(Optional.of(60));
        List<KnowledgePoint> points = List.of(
                new KnowledgePoint("kp1", "命题要素", null, null, "要素", "t1", NOW, "中"),
                new KnowledgePoint("kp2", "法律关系", null, null, "关系", "t1", NOW, "中"));
        when(teaching.findKnowledgePoints(eq("t1"), isNull(), eq(1), anyInt())).thenReturn(page(
                points.toArray(KnowledgePoint[]::new)));
        when(teaching.findKnowledgePoint(anyString())).thenAnswer(invocation -> points.stream()
                .filter(point -> point.pointId().equals(invocation.getArgument(0)))
                .findFirst());
    }

    private static QuestionTypeStatFinding findType(TeachingAnalyticsView view, String type) {
        return new QuestionTypeStatFinding(view.byQuestionType().stream()
                .filter(stat -> type.equals(stat.type())).findFirst().orElseThrow());
    }

    private record QuestionTypeStatFinding(com.seii.legal.function.dto.analytics.AnalyticsViews.QuestionTypeStat stat) {
    }

    private static com.seii.legal.function.dto.analytics.AnalyticsViews.StageAgreement stage(
            AnnotationAnalyticsView view, String stage) {
        return view.agreement().byStage().stream()
                .filter(item -> stage.equals(item.stage())).findFirst().orElseThrow();
    }

    private static Set<String> hintTitles(AnnotatorFeedbackView view) {
        return view.feedbackHints().stream().map(FeedbackHint::title).collect(Collectors.toSet());
    }

    private void login(String accountId, IdentityType identity) {
        when(sessions.findByCredential("cred")).thenReturn(Optional.of(
                new LoginUser(accountId, identity == IdentityType.TEACHER
                        ? SystemType.TEACHING : SystemType.ANNOTATION,
                        identity, "cred", NOW.plusHours(1))));
    }

    private void stubAccounts(Account... accountList) {
        Map<String, Account> map = new LinkedHashMap<>();
        for (Account account : accountList) {
            map.put(account.accountId(), account);
            when(accounts.findById(account.accountId())).thenReturn(Optional.of(account));
        }
        when(accounts.findByIds(anyCollection())).thenReturn(map);
    }

    private static Account account(String id, String name, IdentityType identity) {
        SystemType system = identity == IdentityType.TEACHER || identity == IdentityType.STUDENT
                ? SystemType.TEACHING : SystemType.ANNOTATION;
        return new Account(id, id, "pw", name, "课程组", AccountStatus.ENABLED,
                List.of(new Role(identity.name(), identity.displayName(), system)));
    }

    private static Question question(String id, String type, String stem, String difficulty,
                                     List<String> pointIds) {
        return new Question(id, "c1", "t1", type, stem, null, difficulty, pointIds,
                null, List.of(), null, "v1", 1, "PUBLISHED");
    }

    private static Exercise exercise(String id, String name, LocalDateTime publishedAt) {
        return new Exercise(id, "c1", "t1", name, List.of(), NOW.plusDays(7), "PUBLISHED",
                publishedAt.minusHours(1), null, false, "v1", publishedAt, false);
    }

    private static AnswerRecord answer(String id, String exerciseId, String studentId, double score,
                                       String status, String submittedAt) {
        return new AnswerRecord(id, exerciseId, studentId, null, "{}",
                LocalDateTime.parse(submittedAt), score, status, null, "t1");
    }

    private static AnswerItem item(String answerId, String questionId, double score,
                                   List<DifferenceItem> differences) {
        return new AnswerItem(null, answerId, questionId, "ans", score, differences, 1);
    }

    private static AnnotationTask task(String taskId, String arbiterId, String finalReviewerId,
                                       String name, TaskStatus status, String documentId) {
        return new AnnotationTask(taskId, SystemType.ANNOTATION, name, "说明",
                NOW.plusDays(1), "v1", documentId, List.of("a1", "a2"), arbiterId, status,
                true, "u-mgr", NOW.minusDays(1), null, TaskWorkflow.full(), finalReviewerId);
    }

    private static TaskRound round(String roundId, String taskId, String documentId, RoundType type) {
        return new TaskRound(roundId, taskId, documentId, type, 1, "OPEN", NOW, null);
    }

    private static Submission submission(String id, String taskId, String documentId, RoundType type,
                                         String roundId, String annotatorId, String content) {
        return submission(id, taskId, documentId, type, roundId, annotatorId, content, NOW);
    }

    private static Submission submission(String id, String taskId, String documentId, RoundType type,
                                         String roundId, String annotatorId, String content,
                                         LocalDateTime submittedAt) {
        return new Submission(id, taskId, documentId, type, roundId, annotatorId,
                submittedAt, "v1", content, SubmissionStatus.SUBMITTED, null);
    }

    private static AdjudicationRecord decision(String decisionId, String taskId, String documentId,
                                               String roundId, String conflictId) {
        return new AdjudicationRecord(decisionId, taskId, documentId, RoundType.STRUCTURED,
                roundId, conflictId, "区间标注", "要素", "A", "B", "选择标注员", "采用A",
                "u-arb", NOW, null, null, null, null, null);
    }

    private static <T> PageResult<T> page(T... records) {
        List<T> list = Arrays.asList(records);
        return new PageResult<>(list, list.size(), 1, 10000);
    }
}
