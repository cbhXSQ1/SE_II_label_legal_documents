package com.seii.legal.function.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.QuestionStatus;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiBatch;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiEvent;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiSuggestion;
import com.seii.legal.data.entity.AiModels.AiWorkspaceDraft;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.AnswerItem;
import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.AnswerTiming;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.DiagramReview;
import com.seii.legal.data.entity.DifferenceItem;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Exercise;
import com.seii.legal.data.entity.ExpertQuestion;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.LearningRecord;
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
import com.seii.legal.function.dto.analytics.AnalyticsViews.ActionAdoption;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AiAdoption;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotatorFeedbackView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotationAnalyticsView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.FeedbackHint;
import com.seii.legal.function.dto.analytics.AnalyticsViews.KnowledgePointStat;
import com.seii.legal.function.dto.analytics.AnalyticsViews.Recommendation;
import com.seii.legal.function.dto.analytics.AnalyticsViews.StudentAnalytics;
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
import org.mockito.ArgumentCaptor;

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
import static org.mockito.Mockito.verify;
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

    @Test
    void teachingComputesAnswerAndMaterialLearningDurations() {
        stubAccounts(
                account("t1", "赵老师", IdentityType.TEACHER),
                account("s1", "张三", IdentityType.STUDENT),
                account("s2", "李四", IdentityType.STUDENT));
        login("t1", IdentityType.TEACHER);
        stubTeachingClass();
        Question q1 = question("q1", "单选", "题", "易", List.of("kp1"));
        Exercise exercise = exercise("e1", "练习1", NOW.minusDays(1));
        when(teaching.findExercises(eq("c1"), isNull(), eq(1), anyInt()))
                .thenReturn(page(exercise));
        when(teaching.findExerciseQuestions("e1")).thenReturn(List.of(q1));
        when(teaching.findAnswers("s1", "e1")).thenReturn(List.of(
                answer("a1", "e1", "s1", 80, "GRADED", "2026-12-16T10:00:00")));
        when(teaching.findAnswerItems("a1")).thenReturn(List.of(item("a1", "q1", 80, List.of())));
        when(teaching.findAnswerTiming("a1")).thenReturn(Optional.of(
                new AnswerTiming("a1", NOW.minusMinutes(2), NOW, 120)));
        LearningMaterial m1 = new LearningMaterial("m1", "材料1", "内容", List.of("kp1"),
                null, "c1", "PUBLISHED", "t1", NOW, "文档", "v1", NOW);
        LearningMaterial m2 = new LearningMaterial("m2", "材料2", "内容", List.of("kp1"),
                null, "c1", "PUBLISHED", "t1", NOW, "文档", "v1", NOW);
        when(teaching.findMaterials("c1", "PUBLISHED", 1, 10000)).thenReturn(page(m1, m2));
        when(teaching.findLearningRecord("s1", "m1")).thenReturn(Optional.of(
                new LearningRecord("s1", "m1", NOW, 300, NOW)));
        when(teaching.findLearningRecord("s1", "m2")).thenReturn(Optional.empty());
        when(teaching.findQuestions(eq("c1"), isNull(), eq(1), anyInt())).thenReturn(page());

        AppResult<TeachingAnalyticsView> result = service.teaching("cred", "c1", "s1", null);

        assertTrue(result.success());
        StudentAnalytics student = result.data().students().get(0);
        assertEquals(120L, student.answerDurationSeconds());
        assertEquals(300L, student.materialDurationSeconds());
        assertEquals(420L, student.totalLearningSeconds());
        assertEquals(1, student.materialsCompleted());
        assertEquals(2, student.materialsTotal());
    }

    @Test
    void annotationPrefersSavedDiagramsForGraphMetricsAndAgreement() {
        stubAccounts(
                account("u-arb", "仲裁员", IdentityType.ARBITER),
                account("a1", "刘标注", IdentityType.ANNOTATOR),
                account("a2", "陈标注", IdentityType.ANNOTATOR));
        login("u-arb", IdentityType.ARBITER);
        AnnotationTask own = task("t1", "u-arb", "u-arb", "任务一",
                TaskStatus.STRUCTURED_PENDING, "d1");
        when(tasks.findAll(isNull(), eq(1), anyInt())).thenReturn(page(own));
        when(documents.findById("d1")).thenReturn(Optional.of(document("d1", "文书一")));
        TaskRound round = round("r1", "t1", "d1", RoundType.STRUCTURED);
        when(tasks.findRounds("t1", "d1")).thenReturn(List.of(round));
        String emptyDiagramContent = json(Map.of(
                "segments", List.of(), "pieces", List.of(),
                "relations", List.of(), "diagram", List.of()));
        when(annotations.findSubmissionsByRound("r1", null)).thenReturn(List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1",
                        emptyDiagramContent),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2",
                        emptyDiagramContent)));
        when(annotations.findAuthoritativeDiagram("r1")).thenReturn(Optional.empty());
        when(annotations.findDiagramByRound("r1", "a1")).thenReturn(Optional.of(new Diagram(
                "dg1", "rel1", List.of("n1", "n2", "n3"),
                List.of("n1->n2", "n2->n3"), null, 1, "APPROVED", "a1", NOW,
                "r1", "ANNOTATOR", false)));
        when(annotations.findDiagramByRound("r1", "a2")).thenReturn(Optional.of(new Diagram(
                "dg2", "rel2", List.of("n1", "n2", "n3"),
                List.of("n1->n2"), null, 1, "APPROVED", "a2", NOW,
                "r1", "ANNOTATOR", false)));
        when(ai.findAnnotationActionUsage()).thenReturn(List.of());
        when(ai.findAllAnnotationAiBatches()).thenReturn(List.of());
        when(ai.findAllAnnotationAiSuggestions()).thenReturn(List.of());
        when(ai.findAllAnnotationAiEvents()).thenReturn(List.of());

        AppResult<AnnotationAnalyticsView> result = service.annotation("cred", null);

        assertTrue(result.success());
        assertEquals(2, result.data().graphMetrics().submissionCount());
        assertEquals(3.0, result.data().graphMetrics().avgNodes());
        assertEquals(1.5, result.data().graphMetrics().avgEdges());
        assertEquals(1, result.data().graphMetrics().isolatedNodes());
        assertEquals(0.5, result.data().graphMetrics().density());
        assertEquals(80.0, stage(result.data(), "DIAGRAM").agreement());
        assertEquals(1, stage(result.data(), "DIAGRAM").conflictCount());
    }

    @Test
    void annotationAggregatesDecisionStatsAndQualityMetrics() {
        stubAccounts(
                account("u-arb", "仲裁员", IdentityType.ARBITER),
                account("a1", "刘标注", IdentityType.ANNOTATOR),
                account("a2", "陈标注", IdentityType.ANNOTATOR));
        login("u-arb", IdentityType.ARBITER);
        AnnotationTask own = task("t1", "u-arb", "u-arb", "任务一",
                TaskStatus.STRUCTURED_PENDING, "d1");
        when(tasks.findAll(isNull(), eq(1), anyInt())).thenReturn(page(own));
        when(documents.findById("d1")).thenReturn(Optional.of(document("d1", "文书一")));
        TaskRound round = round("r1", "t1", "d1", RoundType.STRUCTURED);
        when(tasks.findRounds("t1", "d1")).thenReturn(List.of(round));
        when(annotations.findSubmissionsByRound("r1", null)).thenReturn(List.of());
        when(annotations.findAuthoritativeDiagram("r1")).thenReturn(Optional.of(new Diagram(
                "dg-auth", "rel1", List.of("n1", "n2"), List.of("n1->n2"),
                null, 1, "APPROVED", "u-arb", NOW, "r1", "ARBITER", true)));
        when(adjudications.findDecisionsByRound("r1")).thenReturn(List.of(
                decisionWith("dec1", "t1", "d1", "r1", "c1", "选择标注员", "采用A"),
                decisionWith("dec2", "t1", "d1", "r1", "c2", "  ", "")));
        when(adjudications.findDiagramReviews("t1", "d1")).thenReturn(List.of(
                new DiagramReview("rv1", "t1", "d1", "dg1", "u-rev", NOW, "通过",
                        List.of(), "r1"),
                new DiagramReview("rv2", "t1", "d1", "dg2", "u-rev", NOW, "退回修改",
                        List.of("结构错误"), "r1")));
        when(adjudications.findExpertQuestionsByTask("t1", null)).thenReturn(List.of(
                new ExpertQuestion("q1", "t1", "d1", "c1", "u-exp", "问题1",
                        QuestionStatus.PENDING, NOW, null),
                new ExpertQuestion("q2", "t1", "d1", "c2", "u-exp", "问题2",
                        QuestionStatus.REPLIED, NOW, NOW)));
        when(adjudications.findFinalVersion("t1", "d1")).thenReturn(Optional.of(
                new FinalVersion("fv1", "t1", "d1", "r1", VersionType.FINAL,
                        null, null, null, "dg-final", "v1", "u-arb", NOW, "CONFIRMED")));
        when(ai.findAnnotationActionUsage()).thenReturn(List.of());
        when(ai.findAllAnnotationAiBatches()).thenReturn(List.of());
        when(ai.findAllAnnotationAiSuggestions()).thenReturn(List.of());
        when(ai.findAllAnnotationAiEvents()).thenReturn(List.of());

        AppResult<AnnotationAnalyticsView> result = service.annotation("cred", null);

        assertTrue(result.success());
        assertEquals(2, result.data().decisionStats().decidedCount());
        assertEquals(2, result.data().decisionStats().methodDistribution().size());
        assertTrue(result.data().decisionStats().methodDistribution().stream().anyMatch(item ->
                "选择标注员".equals(item.label()) && item.count() == 1));
        assertTrue(result.data().decisionStats().methodDistribution().stream().anyMatch(item ->
                "未注明".equals(item.label()) && item.count() == 1));
        assertTrue(result.data().decisionStats().outcomeDistribution().stream().anyMatch(item ->
                "采用A".equals(item.label()) && item.count() == 1));
        assertTrue(result.data().decisionStats().outcomeDistribution().stream().anyMatch(item ->
                "未注明".equals(item.label()) && item.count() == 1));
        assertEquals(2, result.data().qualityMetrics().diagramReviewCount());
        assertEquals(1, result.data().qualityMetrics().diagramReturnedCount());
        assertEquals(2, result.data().qualityMetrics().expertQuestionCount());
        assertEquals(1, result.data().qualityMetrics().pendingExpertQuestionCount());
        assertEquals(1, result.data().qualityMetrics().finalVersionCount());
        assertEquals(2, result.data().qualityMetrics().diagramCount());
    }

    @Test
    void annotationComputesAdoptionWithStrictAppliedRules() {
        stubAccounts(
                account("u-arb", "仲裁员", IdentityType.ARBITER),
                account("a1", "刘标注", IdentityType.ANNOTATOR),
                account("a2", "陈标注", IdentityType.ANNOTATOR));
        login("u-arb", IdentityType.ARBITER);
        AnnotationTask own = task("t1", "u-arb", "u-arb", "任务一",
                TaskStatus.STRUCTURED_PENDING, "d1");
        when(tasks.findAll(isNull(), eq(1), anyInt())).thenReturn(page(own));
        when(documents.findById("d1")).thenReturn(Optional.of(document("d1", "文书一")));
        TaskRound cuttingRound = new TaskRound("r0", "t1", "d1", RoundType.CUTTING, 1,
                "CLOSED", NOW.minusDays(2), NOW.minusDays(2));
        TaskRound structuredRound = new TaskRound("r1", "t1", "d1", RoundType.STRUCTURED, 1,
                "OPEN", NOW.minusDays(1), null);
        when(tasks.findRounds("t1", "d1")).thenReturn(List.of(cuttingRound, structuredRound));

        String cuttingContent = json(Map.of(
                "segments", List.of(
                        segment("C1", 0, 2, ""),
                        segment("C2", 2, 4, ""),
                        segment("C3", 4, 6, ""),
                        segment("C4", 5, 9, ""),
                        segment("C5", 10, 20, ""),
                        segment("C6", 11, 12, "")),
                "pieces", List.of(),
                "relations", List.of(),
                "diagram", List.of()));
        String structuredContent = json(Map.of(
                "segments", List.of(
                        segment("P1", 0, 2, "SF"),
                        segment("P2", 2, 4, "SM"),
                        segment("P4", 4, 6, "SF")),
                "pieces", List.of(),
                "relations", List.of(
                        relation("S", List.of("P1", "P2")),
                        relation("S", List.of("P2", "P4")),
                        relation("I", List.of("P1", "P3"))),
                "diagram", List.of()));
        when(annotations.findSubmissionsByRound("r0", null)).thenReturn(List.of(
                submission("s0", "t1", "d1", RoundType.CUTTING, "r0", "a1",
                        cuttingContent, NOW.minusDays(2))));
        when(annotations.findSubmissionsByRound("r1", null)).thenReturn(List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1",
                        structuredContent, NOW.minusDays(1))));

        AnnotationAiBatch bCut = aiBatch("b-cut", "CUTTING_ANNOTATE", "CUTTING", 5,
                "ACTIVE", "a1", NOW.minusDays(2));
        AnnotationAiBatch bEl = aiBatch("b-el", "ELEMENT_ANNOTATE", "STRUCTURED", 4,
                "ACTIVE", "a1", NOW.minusDays(1));
        AnnotationAiBatch bRel = aiBatch("b-rel", "RELATION_ANNOTATE", "STRUCTURED", 4,
                "ACTIVE", "a1", NOW.minusDays(1).plusSeconds(1));
        AnnotationAiBatch bSup = aiBatch("b-sup", "ELEMENT_ANNOTATE", "STRUCTURED", 2,
                "SUPERSEDED", "a1", NOW.minusDays(3));
        AnnotationAiBatch bDraft = aiBatch("b-draft", "ELEMENT_ANNOTATE", "STRUCTURED", 3,
                "ACTIVE", "a2", NOW.minusHours(2));
        List<AnnotationAiSuggestion> suggestions = new ArrayList<>();
        suggestions.add(aiSuggestion("cut1", "b-cut", "CUTTING_ANNOTATE", "CUT|0:2", 0));
        suggestions.add(aiSuggestion("cut2", "b-cut", "CUTTING_ANNOTATE", "CUT|2:6", 1));
        suggestions.add(aiSuggestion("cut3", "b-cut", "CUTTING_ANNOTATE", "CUT|6:8", 2));
        suggestions.add(aiSuggestion("cut4", "b-cut", "CUTTING_ANNOTATE", "CUT|20:24", 3));
        suggestions.add(aiSuggestion("cut5", "b-cut", "CUTTING_ANNOTATE", "CUT|11:12", 4));
        suggestions.add(aiSuggestion("el1", "b-el", "ELEMENT_ANNOTATE", "EL|P1|SF", 0));
        suggestions.add(aiSuggestion("el2", "b-el", "ELEMENT_ANNOTATE", "EL|P2|GF", 1));
        suggestions.add(aiSuggestion("el3", "b-el", "ELEMENT_ANNOTATE", "EL|P3|GF", 2));
        suggestions.add(aiSuggestion("el4", "b-el", "ELEMENT_ANNOTATE", "EL|P4|SF", 3));
        suggestions.add(aiSuggestion("rel1", "b-rel", "RELATION_ANNOTATE", "REL|S(P1,P2)", 0));
        suggestions.add(aiSuggestion("rel2", "b-rel", "RELATION_ANNOTATE", "REL|S(P2,P3)", 1));
        suggestions.add(aiSuggestion("rel3", "b-rel", "RELATION_ANNOTATE", "REL|J(P1,P3)", 2));
        suggestions.add(aiSuggestion("rel4", "b-rel", "RELATION_ANNOTATE", "REL|A(P1,P4)", 3));
        suggestions.add(aiSuggestion("sup1", "b-sup", "ELEMENT_ANNOTATE", "EL|P1|SF", 0));
        suggestions.add(aiSuggestion("sup2", "b-sup", "ELEMENT_ANNOTATE", "EL|P2|SF", 1));
        suggestions.add(aiSuggestion("draft1", "b-draft", "ELEMENT_ANNOTATE", "EL|P5|SF", 0));
        suggestions.add(aiSuggestion("draft2", "b-draft", "ELEMENT_ANNOTATE", "EL|P6|SF", 1));
        suggestions.add(aiSuggestion("draft3", "b-draft", "ELEMENT_ANNOTATE", "EL|P7|SF", 2));
        List<AnnotationAiEvent> events = new ArrayList<>();
        for (String id : List.of("cut1", "cut2", "cut3", "cut4")) {
            events.add(aiEvent("ev-" + id, id, "b-cut", "APPLIED", NOW.minusHours(1)));
        }
        for (String id : List.of("el1", "el2")) {
            events.add(aiEvent("ev-" + id, id, "b-el", "APPLIED", NOW.minusHours(1)));
        }
        for (String id : List.of("rel1", "rel2", "rel3")) {
            events.add(aiEvent("ev-" + id, id, "b-rel", "APPLIED", NOW.minusHours(1)));
        }
        when(ai.findAnnotationActionUsage()).thenReturn(List.of());
        when(ai.findAnnotationMessageUsage()).thenReturn(List.of());
        when(ai.findAllWorkspaces()).thenReturn(List.of());
        when(ai.findAllAnnotationAiBatches()).thenReturn(
                List.of(bCut, bEl, bRel, bSup, bDraft));
        when(ai.findAllAnnotationAiSuggestions()).thenReturn(suggestions);
        when(ai.findAllAnnotationAiEvents()).thenReturn(events);

        AppResult<AnnotationAnalyticsView> result = service.annotation("cred", null);

        assertTrue(result.success());
        AiAdoption adoption = result.data().aiUsage().adoption();
        assertTrue(adoption.available());
        assertEquals("EVENT", adoption.source());
        assertEquals(5, adoption.generatedBatches());
        assertEquals(18, adoption.generatedCount());
        assertEquals(3, adoption.draftCount());
        assertEquals(13, adoption.activeCount());
        assertEquals(9, adoption.appliedCount());
        assertEquals(3, adoption.adoptedCount());
        assertEquals(5, adoption.modifiedCount());
        assertEquals(5, adoption.discardedCount());
        assertEquals(2, adoption.coincidentalMatchCount());
        assertEquals(23.1, adoption.strictAdoptionRate());
        assertEquals(38.5, adoption.modifiedAdoptionRate());
        assertEquals(61.5, adoption.utilizationRate());
        assertEquals(38.5, adoption.discardRate());
        assertEquals(62.5, adoption.modificationRatio());
        assertNotNull(adoption.note());
        ActionAdoption cutting = actionAdoption(adoption, "CUTTING_ANNOTATE");
        assertEquals(5, cutting.generatedCount());
        assertEquals(5, cutting.activeCount());
        assertEquals(4, cutting.appliedCount());
        assertEquals(1, cutting.adoptedCount());
        assertEquals(2, cutting.modifiedCount());
        assertEquals(2, cutting.discardedCount());
        assertEquals(20.0, cutting.strictAdoptionRate());
        assertEquals(40.0, cutting.modifiedAdoptionRate());
        assertEquals(60.0, cutting.utilizationRate());
        assertEquals(40.0, cutting.discardRate());
        ActionAdoption element = actionAdoption(adoption, "ELEMENT_ANNOTATE");
        assertEquals(9, element.generatedCount());
        assertEquals(4, element.activeCount());
        assertEquals(2, element.appliedCount());
        assertEquals(1, element.adoptedCount());
        assertEquals(1, element.modifiedCount());
        assertEquals(2, element.discardedCount());
        assertEquals(25.0, element.strictAdoptionRate());
        assertEquals(25.0, element.modifiedAdoptionRate());
        assertEquals(50.0, element.discardRate());
        ActionAdoption relation = actionAdoption(adoption, "RELATION_ANNOTATE");
        assertEquals(4, relation.generatedCount());
        assertEquals(4, relation.activeCount());
        assertEquals(3, relation.appliedCount());
        assertEquals(1, relation.adoptedCount());
        assertEquals(2, relation.modifiedCount());
        assertEquals(1, relation.discardedCount());
        assertEquals(25.0, relation.strictAdoptionRate());
        assertEquals(50.0, relation.modifiedAdoptionRate());
        assertEquals(75.0, relation.utilizationRate());
        assertEquals(25.0, relation.discardRate());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AnnotationAiSuggestion>> captor = ArgumentCaptor.forClass(List.class);
        verify(ai).updateAnnotationAiSuggestionOutcomes(captor.capture());
        Map<String, AnnotationAiSuggestion> updatedById = captor.getValue().stream()
                .collect(Collectors.toMap(AnnotationAiSuggestion::suggestionId, item -> item));
        assertEquals("FINAL_ADOPTED", updatedById.get("cut1").finalOutcome());
        assertEquals("FINAL_MODIFIED", updatedById.get("cut2").finalOutcome());
        assertEquals("FINAL_DISCARDED", updatedById.get("cut4").finalOutcome());
        assertFalse(updatedById.get("cut4").coincidentalMatch());
        assertEquals("FINAL_DISCARDED", updatedById.get("cut5").finalOutcome());
        assertTrue(updatedById.get("cut5").coincidentalMatch());
        assertEquals("FINAL_MODIFIED", updatedById.get("el2").finalOutcome());
        assertEquals("FINAL_DISCARDED", updatedById.get("el4").finalOutcome());
        assertTrue(updatedById.get("el4").coincidentalMatch());
        assertEquals("FINAL_MODIFIED", updatedById.get("rel2").finalOutcome());
        assertEquals("FINAL_MODIFIED", updatedById.get("rel3").finalOutcome());
        assertEquals("FINAL_DISCARDED", updatedById.get("rel4").finalOutcome());
    }

    @Test
    void annotationAiUsageAggregatesModelsWorkspacesAndUnavailableAdoption() {
        stubAccounts(
                account("u-arb", "仲裁员", IdentityType.ARBITER),
                account("a1", "刘标注", IdentityType.ANNOTATOR),
                account("a2", "陈标注", IdentityType.ANNOTATOR));
        login("u-arb", IdentityType.ARBITER);
        AnnotationTask own = task("t1", "u-arb", "u-arb", "任务一",
                TaskStatus.STRUCTURED_PENDING, "d1");
        when(tasks.findAll(isNull(), eq(1), anyInt())).thenReturn(page(own));
        when(documents.findById("d1")).thenReturn(Optional.empty());
        when(tasks.findRounds("t1", "d1")).thenReturn(List.of());
        when(ai.findAnnotationActionUsage()).thenReturn(List.of());
        when(ai.findAllAnnotationAiBatches()).thenReturn(List.of());
        when(ai.findAllAnnotationAiSuggestions()).thenReturn(List.of());
        when(ai.findAllAnnotationAiEvents()).thenReturn(List.of());
        when(ai.findAllWorkspaces()).thenReturn(List.of(
                new AiWorkspaceDraft("a1", "ANNOTATOR", "t1", "d1", "STRUCTURED", "{}", NOW),
                new AiWorkspaceDraft("a1", "ANNOTATOR", "t1", "d2", "CUTTING", "{}", NOW),
                new AiWorkspaceDraft("a1", "ANNOTATOR", "t2", "d1", "STRUCTURED", "{}", NOW)));
        when(ai.findAnnotationMessageUsage()).thenReturn(List.of(
                new AiRepository.AiMessageUsageRow("TASK", "t1", "a1", "CUTTING_ANNOTATE",
                        "gpt-4o", "p1",
                        "{\"prompt_tokens\":100,\"completion_tokens\":50,\"total_tokens\":150}",
                        NOW),
                new AiRepository.AiMessageUsageRow("TASK", "t1", "a2", "ELEMENT_ANNOTATE",
                        "gpt-4o", "p1",
                        "{\"promptTokens\":10,\"completionTokens\":5}",
                        NOW.plusMinutes(1)),
                new AiRepository.AiMessageUsageRow("TASK", "t1", "a1", "RELATION_ANNOTATE",
                        "deepseek", "p2", null, NOW.plusMinutes(2)),
                new AiRepository.AiMessageUsageRow("TASK", "t2", "a1", "CUTTING_ANNOTATE",
                        "other-model", "p3", "{\"prompt_tokens\":99}", NOW),
                new AiRepository.AiMessageUsageRow("TASK", "t1", "a1", "GUIDE_CONTEXT",
                        "guide-model", "p4", "{\"prompt_tokens\":99}", NOW)));

        AppResult<AnnotationAnalyticsView> result = service.annotation("cred", null);

        assertTrue(result.success());
        assertEquals(2, result.data().aiUsage().workspaceDraftCount());
        assertEquals(2, result.data().aiUsage().byModel().size());
        var gpt = result.data().aiUsage().byModel().get(0);
        assertEquals("gpt-4o", gpt.model());
        assertEquals("p1", gpt.providerId());
        assertEquals(2, gpt.count());
        assertEquals(110L, gpt.promptTokens());
        assertEquals(55L, gpt.completionTokens());
        assertEquals(165L, gpt.totalTokens());
        var deepseek = result.data().aiUsage().byModel().get(1);
        assertEquals("deepseek", deepseek.model());
        assertEquals(1, deepseek.count());
        assertEquals(0L, deepseek.totalTokens());

        AiAdoption adoption = result.data().aiUsage().adoption();
        assertFalse(adoption.available());
        assertEquals("NONE", adoption.source());
        assertEquals(0, adoption.generatedBatches());
        assertEquals(0, adoption.generatedCount());
        assertEquals(0, adoption.activeCount());
        assertEquals(0, adoption.adoptedCount());
        assertEquals(0, adoption.modifiedCount());
        assertEquals(0, adoption.discardedCount());
        assertEquals(0, adoption.appliedCount());
        assertEquals(0, adoption.coincidentalMatchCount());
        assertNull(adoption.strictAdoptionRate());
        assertNull(adoption.modifiedAdoptionRate());
        assertNull(adoption.utilizationRate());
        assertNull(adoption.discardRate());
        assertNull(adoption.modificationRatio());
        assertTrue(adoption.byAction().isEmpty());
    }

    @Test
    void annotationMeIncludesPersonalAiUsageAndAdoption() {
        stubAccounts(account("u3", "刘标注", IdentityType.ANNOTATOR));
        login("u3", IdentityType.ANNOTATOR);
        AnnotationTask task = new AnnotationTask("t1", SystemType.ANNOTATION, "任务一", "说明",
                NOW.plusDays(1), "v1", "d1", List.of("u3"), "u-arb", TaskStatus.STRUCTURED_PENDING,
                true, "u-mgr", NOW.minusDays(1), null, TaskWorkflow.full(), "u-arb");
        when(tasks.findAll(isNull(), eq(1), anyInt())).thenReturn(page(task));
        when(documents.findById("d1")).thenReturn(Optional.of(document("d1", "文书一")));
        TaskRound round = round("r1", "t1", "d1", RoundType.CUTTING);
        when(tasks.findRounds("t1", "d1")).thenReturn(List.of(round));
        String cuttingContent = json(Map.of(
                "segments", List.of(segment("C1", 0, 2, "")),
                "pieces", List.of(), "relations", List.of(), "diagram", List.of()));
        when(annotations.findSubmissionsByRound("r1", "u3")).thenReturn(List.of(
                submission("s1", "t1", "d1", RoundType.CUTTING, "r1", "u3",
                        cuttingContent, NOW.minusDays(1))));
        when(ai.findAnnotationActionUsage()).thenReturn(List.of(
                new AiRepository.AiActionUsage("TASK", "t1", "u3", "CUTTING_ANNOTATE", 1)));
        AnnotationAiBatch ownBatch = aiBatch("b-own", "CUTTING_ANNOTATE", "CUTTING", 1,
                "ACTIVE", "u3", NOW.minusDays(1));
        AnnotationAiBatch otherBatch = aiBatch("b-other", "CUTTING_ANNOTATE", "CUTTING", 1,
                "ACTIVE", "other", NOW.minusDays(1));
        AnnotationAiSuggestion suggestion = aiSuggestion("sug1", "b-own",
                "CUTTING_ANNOTATE", "CUT|0:2", 0);
        AnnotationAiSuggestion otherSuggestion = aiSuggestion("sug2", "b-other",
                "CUTTING_ANNOTATE", "CUT|0:2", 0);
        when(ai.findAllAnnotationAiBatches()).thenReturn(List.of(ownBatch, otherBatch));
        when(ai.findAllAnnotationAiSuggestions()).thenReturn(List.of(suggestion, otherSuggestion));
        when(ai.findAllAnnotationAiEvents()).thenReturn(List.of(
                aiEvent("ev1", "sug1", "b-own", "APPLIED", NOW.minusHours(1))));
        when(ai.findAnnotationMessageUsage()).thenReturn(List.of(
                new AiRepository.AiMessageUsageRow("TASK", "t1", "u3", "CUTTING_ANNOTATE",
                        "gpt-4o", "p1",
                        "{\"prompt_tokens\":5,\"completion_tokens\":2}", NOW),
                new AiRepository.AiMessageUsageRow("TASK", "t1", "other", "CUTTING_ANNOTATE",
                        "gpt-4o", "p1", "{\"prompt_tokens\":50}", NOW)));
        when(ai.findAllWorkspaces()).thenReturn(List.of(
                new AiWorkspaceDraft("u3", "ANNOTATOR", "t1", "d1", "CUTTING", "{}", NOW),
                new AiWorkspaceDraft("other", "ANNOTATOR", "t1", "d1", "CUTTING", "{}", NOW)));

        AppResult<AnnotatorFeedbackView> result = service.annotationMe("cred");

        assertTrue(result.success());
        var aiUsage = result.data().aiUsage();
        assertNotNull(aiUsage);
        assertEquals(1, aiUsage.workspaceDraftCount());
        assertEquals(1, aiUsage.byModel().size());
        assertEquals(1, aiUsage.byModel().get(0).count());
        assertEquals(5L, aiUsage.byModel().get(0).promptTokens());
        assertEquals(2L, aiUsage.byModel().get(0).completionTokens());
        assertEquals(7L, aiUsage.byModel().get(0).totalTokens());
        assertTrue(aiUsage.adoption().available());
        assertEquals("EVENT", aiUsage.adoption().source());
        assertEquals(1, aiUsage.adoption().activeCount());
        assertEquals(1, aiUsage.adoption().adoptedCount());
        assertEquals(100.0, aiUsage.adoption().strictAdoptionRate());
        assertEquals(1, aiUsage.totalActions());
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
        return decisionWith(decisionId, taskId, documentId, roundId, conflictId,
                "选择标注员", "采用A");
    }

    private static AdjudicationRecord decisionWith(
            String decisionId, String taskId, String documentId, String roundId,
            String conflictId, String method, String result) {
        return new AdjudicationRecord(decisionId, taskId, documentId, RoundType.STRUCTURED,
                roundId, conflictId, "区间标注", "要素", "A", "B", method, result,
                "u-arb", NOW, null, null, null, null, null);
    }

    private static Document document(String id, String title) {
        return new Document(id, title, "案号", "判决书", "甲乙丙丁戊己庚辛",
                null, "u-mgr", NOW, "PUBLIC", SystemType.ANNOTATION, null, null);
    }

    private static final ObjectMapper TEST_JSON = new ObjectMapper();

    private static String json(Object value) {
        try {
            return TEST_JSON.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static Map<String, Object> segment(String id, int start, int end, String type) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("start", start);
        row.put("end", end);
        row.put("type", type);
        return row;
    }

    private static Map<String, Object> relation(String type, List<String> members) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("type", type);
        row.put("members", members);
        return row;
    }

    private static AnnotationAiBatch aiBatch(
            String id, String action, String roundType, int itemCount,
            String status, String accountId, LocalDateTime generatedAt) {
        return new AnnotationAiBatch(id, "t1", "d1", "r1", roundType, accountId,
                "ANNOTATOR", action, "p1", "gpt-4o", "v1", null, itemCount, status,
                generatedAt);
    }

    private static AnnotationAiSuggestion aiSuggestion(
            String id, String batchId, String action, String coreKey, int ordinal) {
        return new AnnotationAiSuggestion(id, batchId, action, ordinal, coreKey, 1,
                "{}", false, false, "PENDING", false, null, NOW, null);
    }

    private static AnnotationAiEvent aiEvent(
            String id, String suggestionId, String batchId, String eventType,
            LocalDateTime createdAt) {
        return new AnnotationAiEvent(id, suggestionId, batchId, "t1", "d1", "CUTTING",
                "a1", "CUTTING_ANNOTATE", eventType, null, null, null, createdAt);
    }

    private static ActionAdoption actionAdoption(AiAdoption adoption, String action) {
        return adoption.byAction().stream()
                .filter(item -> action.equals(item.action()))
                .findFirst().orElseThrow();
    }

    private static <T> PageResult<T> page(T... records) {
        List<T> list = Arrays.asList(records);
        return new PageResult<>(list, list.size(), 1, 10000);
    }
}
