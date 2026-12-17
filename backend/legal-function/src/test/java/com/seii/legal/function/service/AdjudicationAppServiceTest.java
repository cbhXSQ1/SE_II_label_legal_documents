package com.seii.legal.function.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.QuestionStatus;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskPhase;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.DiagramReview;
import com.seii.legal.data.entity.DiffItem;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.ExpertQuestion;
import com.seii.legal.data.entity.ExpertReply;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AdjudicationRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.adjudication.DecideCommand;
import com.seii.legal.function.dto.adjudication.DiagramError;
import com.seii.legal.function.dto.adjudication.DiagramReviewCommand;
import com.seii.legal.function.dto.adjudication.DocumentReadinessView;
import com.seii.legal.function.dto.adjudication.ExpertQuestionCommand;
import com.seii.legal.function.dto.adjudication.ExpertQuestionCreated;
import com.seii.legal.function.dto.adjudication.ExpertQuestionView;
import com.seii.legal.function.dto.adjudication.ExpertReplyCommand;
import com.seii.legal.function.dto.adjudication.FinalConfirmCommand;
import com.seii.legal.function.dto.adjudication.FinalConfirmTaskCommand;
import com.seii.legal.function.dto.adjudication.FinalQuery;
import com.seii.legal.function.dto.adjudication.FinalResultView;
import com.seii.legal.function.dto.adjudication.FinalReadinessView;
import com.seii.legal.function.dto.adjudication.FinalVersionView;
import com.seii.legal.function.dto.adjudication.IntervalConflictList;
import com.seii.legal.function.dto.adjudication.IntervalConflictQuery;
import com.seii.legal.function.dto.adjudication.ReturnToRoundCommand;
import com.seii.legal.function.dto.adjudication.RoundReturnCommand;
import com.seii.legal.function.dto.adjudication.RoundSubmitCommand;
import com.seii.legal.function.dto.adjudication.IntervalValue;
import com.seii.legal.function.dto.adjudication.UnifiedCutCommand;
import com.seii.legal.function.dto.adjudication.UnifiedCutView;
import com.seii.legal.function.event.DomainNotificationEvent;
import com.seii.legal.function.support.AnnotationPayloadAdapter;
import com.seii.legal.function.support.ExpertQuestionDraftFactory;
import com.seii.legal.function.support.ExpertQuestionReadModel;
import com.seii.legal.function.support.FinalAnnotationComposer;
import com.seii.legal.function.support.RoundPolicy;
import com.seii.legal.function.support.TaskStateResolver;
import com.seii.legal.rule.adjudication.AdjudicationRule;
import com.seii.legal.rule.annotation.DiagramRule;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalBlock;
import com.seii.legal.rule.interval.IntervalCell;
import com.seii.legal.rule.interval.IntervalResult;
import com.seii.legal.rule.interval.IntervalRule;
import com.seii.legal.rule.notification.NotificationService;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdjudicationAppServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 10, 0);

    private final FakeSessionRepository sessions = new FakeSessionRepository();
    private final FakeAccountRepository accounts = new FakeAccountRepository();
    private final FakeTaskRepository tasks = new FakeTaskRepository();
    private final FakeAnnotationRepository annotations = new FakeAnnotationRepository();
    private final FakeAdjudicationRepository adjudications = new FakeAdjudicationRepository();
    private final FakeDocumentRepository documents = new FakeDocumentRepository();
    private final FakeIdentityRule identities = new FakeIdentityRule();
    private final FakeAdjudicationRule rule = new FakeAdjudicationRule();
    private final FakeDiagramRule diagramRule = new FakeDiagramRule();
    private final FakeIntervalRule intervalRule = new FakeIntervalRule();
    private final FakeNotificationService notifications = new FakeNotificationService();
    private final List<com.seii.legal.function.event.DomainNotificationEvent> events = new ArrayList<>();
    private final RoundPolicy roundPolicy = new RoundPolicy();
    private final TaskStateResolver stateResolver =
            new TaskStateResolver(tasks, annotations, adjudications, roundPolicy);
    private final ExpertQuestionReadModel expertQuestionReadModel =
            new ExpertQuestionReadModel(adjudications, tasks, documents, annotations);
    private final AdjudicationAppService service = new AdjudicationAppService(
            sessions, accounts, tasks, annotations, adjudications, documents, identities, rule, diagramRule,
            new AnnotationPayloadAdapter(new ObjectMapper()),
            new FinalAnnotationComposer(new AnnotationPayloadAdapter(new ObjectMapper())),
            intervalRule, notifications,
            roundPolicy, new TaskLifecycleService(tasks, roundPolicy), stateResolver,
            expertQuestionReadModel, new ExpertQuestionDraftFactory(documents),
            event -> events.add((DomainNotificationEvent) event));

    @Test
    void intervalConflictsMapsBlocksValuesAndRealNames() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "GF")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "SM")));
        intervalRule.result = new IntervalResult(66.7, 33.3, List.of(new IntervalBlock(2, 3, "丙",
                List.of(new IntervalCell("a1", "刘标注", "GF", true, 2, 3),
                        new IntervalCell("a2", "陈标注", "SM", true, 2, 3)))));

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertTrue(result.success());
        assertEquals(2, result.data().annotators().size());
        assertEquals("刘标注", result.data().annotators().get(0).name());
        assertEquals("陈标注", result.data().annotators().get(1).name());
        assertEquals(66.7, result.data().agreement());
        assertEquals(33.3, result.data().difference());
        assertEquals(1, result.data().conflicts().size());
        var conflict = result.data().conflicts().get(0);
        assertEquals("i-2-3", conflict.conflictId());
        assertEquals(2, conflict.start());
        assertEquals(3, conflict.end());
        assertEquals("丙", conflict.text());
        assertEquals("区间标注", conflict.differenceType());
        assertEquals("a1", conflict.values().get(0).annotatorId());
        assertEquals("GF", conflict.values().get(0).type());
        assertEquals("丙", conflict.values().get(0).detail());
        assertEquals(2, conflict.values().get(0).elementStart());
        assertEquals(3, conflict.values().get(0).elementEnd());
        assertEquals("SM", conflict.values().get(1).value());
        assertFalse(conflict.decided());
        assertEquals(2, intervalRule.lastAnnotations.size());
        assertEquals(2, intervalRule.lastAnnotations.get(0).elements().size());
    }

    @Test
    void intervalConflictsMapsElementBoundariesWhenTypeIsSame() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "SM")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "SM")));
        // 类型相同但 element 边界不同：规则层也会输出 block，功能层需保留真实边界。
        intervalRule.result = new IntervalResult(80.0, 20.0, List.of(new IntervalBlock(2, 3, "丙",
                List.of(new IntervalCell("a1", "刘标注", "SM", true, 1, 3),
                        new IntervalCell("a2", "陈标注", "SM", true, 2, 4)))));

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertTrue(result.success());
        var values = result.data().conflicts().get(0).values();
        assertEquals("SM", values.get(0).type());
        assertEquals("SM", values.get(1).type());
        assertEquals(1, values.get(0).elementStart());
        assertEquals(3, values.get(0).elementEnd());
        assertEquals(2, values.get(1).elementStart());
        assertEquals(4, values.get(1).elementEnd());
    }

    @Test
    void intervalConflictsUsesCutLabelWhenCellTypeIsEmpty() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.CUTTING);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.CUTTING, "r1", "a1", annotationJson("", "")),
                submission("s2", "t1", "d1", RoundType.CUTTING, "r1", "a2", annotationJson("", "")));
        intervalRule.result = new IntervalResult(50.0, 50.0, List.of(new IntervalBlock(0, 2, "甲乙",
                List.of(new IntervalCell("a1", "刘标注", null, true, 0, 2),
                        new IntervalCell("a2", "陈标注", null, false, null, null)))));

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.CUTTING, List.of()));

        assertTrue(result.success());
        var values = result.data().conflicts().get(0).values();
        assertEquals("切分", values.get(0).type());
        assertEquals("切分 [0,2)", values.get(0).value());
        assertTrue(values.get(0).covered());
        assertEquals("", values.get(1).value());
        assertFalse(values.get(1).covered());
    }

    @Test
    void intervalConflictsReadsSelectedAnnotatorFromObjectValueB() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "SM")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "GF")));
        intervalRule.result = new IntervalResult(66.7, 33.3, List.of(new IntervalBlock(2, 3, "丙",
                List.of(new IntervalCell("a1", "刘标注", "SM", true, 2, 3),
                        new IntervalCell("a2", "陈标注", "GF", true, 2, 3)))));
        adjudications.decisionsByRound = List.of(new AdjudicationRecord(
                "dec-object", "t1", "d1", RoundType.STRUCTURED, "r1", "i-2-3",
                "区间标注", "2:3", "GF",
                "{\"selectedAnnotatorId\":\"a2\",\"selectedValue\":\"GF\",\"values\":["
                        + "{\"annotatorId\":\"a1\",\"annotatorName\":\"刘标注\",\"type\":\"SM\",\"value\":\"SM\"},"
                        + "{\"annotatorId\":\"a2\",\"annotatorName\":\"陈标注\",\"type\":\"GF\",\"value\":\"GF\"}]}",
                // method 故意写成另一位标注员，验证 valueB 的 selectedAnnotatorId 优先。
                "选择 刘标注", "GF", "u-arb", NOW,
                null, null, null, "按结构化载荷回读", null));

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertTrue(result.success());
        var conflict = result.data().conflicts().get(0);
        assertEquals("a2", conflict.selectedAnnotatorId());
        assertEquals("GF", conflict.selectedValue());
    }

    @Test
    void intervalConflictsAddsRelationRowsWithStableKeys() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1",
                        relationAnnotationJson("P2", 3, "丙", "S(P1, P2)")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2",
                        relationAnnotationJson("P3", 4, "丙丁", "S(P1, P3)")));
        intervalRule.result = new IntervalResult(100.0, 0.0, List.of());

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertTrue(result.success());
        assertEquals(1, result.data().relationConflicts());
        assertEquals(1, result.data().conflicts().size());
        var relation = result.data().conflicts().get(0);
        assertTrue(relation.conflictId().matches("r-0-4-[0-9a-f]{8}"));
        assertEquals("关系", relation.differenceType());
        assertEquals(0, relation.start());
        assertEquals(4, relation.end());
        assertEquals("甲乙丙丁", relation.text());
        assertEquals(2, relation.values().size());
        assertEquals("关系", relation.values().get(0).type());
        assertEquals("S(P1, P2)", relation.values().get(0).value());
        assertEquals("S(P1, P3)", relation.values().get(1).value());
        assertTrue(relation.values().get(0).covered());
        assertEquals(0, relation.values().get(0).elementStart());
        assertEquals(3, relation.values().get(0).elementEnd());
        // 关系行不改变标签加权一致度。
        assertEquals(100.0, result.data().agreement());
        assertEquals(0.0, result.data().difference());
        assertTrue(result.data().warnings().isEmpty());

        // 用第一次得到的稳定 conflictId 模拟已裁定记录，确认关系行也能回读。
        String conflictId = relation.conflictId();
        adjudications.decisionsByRound = List.of(new AdjudicationRecord(
                "dec-relation", "t1", "d1", RoundType.STRUCTURED, "r1", conflictId,
                "关系", "0:3", "S(P1, P2)",
                "[{\"annotatorId\":\"a1\",\"annotatorName\":\"刘标注\",\"type\":\"关系\","
                        + "\"value\":\"S(P1, P2)\",\"covered\":true}]",
                "选择 刘标注", "S(P1, P2)", "u-arb", NOW,
                null, null, null, "按关系走向裁定", null));
        AppResult<IntervalConflictList> reread = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));
        assertTrue(reread.success());
        var decidedRelation = reread.data().conflicts().get(0);
        assertTrue(decidedRelation.decided());
        assertEquals("a1", decidedRelation.selectedAnnotatorId());
        assertEquals("S(P1, P2)", decidedRelation.selectedValue());
        assertEquals("按关系走向裁定", decidedRelation.reason());
    }

    @Test
    void intervalConflictsWarnsWhenSubmissionCannotAlign() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                // 有 pieces 但没有 offset，且文本不是原文子串，提取后元素为空。
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1",
                        "{\"pieces\":[{\"id\":\"P9\",\"type\":\"SM\",\"text\":\"戊\"}]}"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", ""));
        intervalRule.result = new IntervalResult(100.0, 0.0, List.of());

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertTrue(result.success());
        assertEquals(0, result.data().relationConflicts());
        assertTrue(result.data().conflicts().isEmpty());
        assertEquals(2, result.data().warnings().size());
        assertTrue(result.data().warnings().get(0).contains("刘标注"));
        assertTrue(result.data().warnings().get(0).contains("无法与原文对齐"));
        assertTrue(result.data().warnings().get(1).contains("陈标注"));
        assertTrue(result.data().warnings().get(1).contains("提交为空"));
    }

    @Test
    void intervalConflictsFiltersRequestedAnnotators() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "GF")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "SM")));

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of("a2")));

        assertTrue(result.success());
        assertEquals(1, result.data().annotators().size());
        assertEquals("a2", result.data().annotators().get(0).id());
        assertEquals(1, intervalRule.lastAnnotations.size());
        assertEquals("a2", intervalRule.lastAnnotations.get(0).annotatorId());
    }

    @Test
    void intervalConflictsBackfillsDecisionSelectionAndReason() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "GF")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "SM")));
        intervalRule.result = new IntervalResult(66.7, 33.3, List.of(new IntervalBlock(2, 3, "丙",
                List.of(new IntervalCell("a1", "刘标注", "GF", true, 2, 3),
                        new IntervalCell("a2", "陈标注", "SM", true, 2, 3)))));
        adjudications.decisionsByRound = List.of(new AdjudicationRecord(
                "dec-i-2-3", "t1", "d1", RoundType.STRUCTURED, "r1", "i-2-3",
                "区间标注", "2:3", "GF",
                "[{\"annotatorId\":\"a1\",\"annotatorName\":\"刘标注\",\"type\":\"GF\",\"value\":\"GF\",\"covered\":true},"
                        + "{\"annotatorId\":\"a2\",\"annotatorName\":\"陈标注\",\"type\":\"SM\",\"value\":\"SM\",\"covered\":true}]",
                "选择 刘标注", "GF", "u-arb", NOW, null, null, null, "按指南应为一般事实判断", null));

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertTrue(result.success());
        var conflict = result.data().conflicts().get(0);
        assertTrue(conflict.decided());
        assertEquals("a1", conflict.selectedAnnotatorId());
        assertEquals("GF", conflict.selectedValue());
        assertEquals("选择 刘标注", conflict.method());
        assertEquals("按指南应为一般事实判断", conflict.reason());
    }

    @Test
    void intervalDecisionCanBeReadBackAfterDecide() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "SM")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "GF")));
        intervalRule.result = new IntervalResult(66.7, 33.3, List.of(new IntervalBlock(2, 3, "丙",
                List.of(new IntervalCell("a1", "刘标注", "SM", true, 2, 3),
                        new IntervalCell("a2", "陈标注", "GF", true, 2, 3)))));
        AppResult<IntervalConflictList> before = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));
        assertTrue(before.success());
        var row = before.data().conflicts().get(0);
        assertFalse(row.decided());

        String valuesJson = "[{\"annotatorId\":\"a1\",\"annotatorName\":\"刘标注\",\"type\":\"SM\",\"value\":\"SM\",\"covered\":true},"
                + "{\"annotatorId\":\"a2\",\"annotatorName\":\"陈标注\",\"type\":\"GF\",\"value\":\"GF\",\"covered\":true}]";
        AppResult<Void> decided = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, row.conflictId(), "区间标注", "2:3",
                "GF", valuesJson, "选择 陈标注", "GF", "按指南应为一般事实判断", null));

        assertTrue(decided.success());
        assertEquals("i-2-3", adjudications.lastDecision.conflictId());
        assertEquals("2:3", adjudications.lastDecision.differenceObject());
        assertEquals("GF", adjudications.lastDecision.valueA());

        AppResult<IntervalConflictList> after = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));
        assertTrue(after.success());
        var reread = after.data().conflicts().get(0);
        assertTrue(reread.decided());
        assertEquals("a2", reread.selectedAnnotatorId());
        assertEquals("GF", reread.selectedValue());
        assertEquals("选择 陈标注", reread.method());
        assertEquals("按指南应为一般事实判断", reread.reason());
    }

    @Test
    void intervalConflictsRequiresSubmissions() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of();

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertTrue(result.success());
        assertFalse(result.data().hasSubmissions());
        assertTrue(result.data().conflicts().isEmpty());
    }

    @Test
    void intervalConflictsRejectsNonArbiterOfTask() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-other", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertFalse(result.success());
        assertEquals("只有本任务仲裁员可以裁定", result.message());
    }

    @Test
    void decideSavesDecisionWithCurrentRound() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));

        assertTrue(result.success());
        AdjudicationRecord saved = adjudications.lastDecision;
        assertNotNull(saved);
        assertEquals("r1", saved.roundId());
        assertEquals("u-arb", saved.arbiterId());
        assertEquals("SM", saved.result());
    }

    @Test
    void decideRequiresReason() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", " ", null));

        assertFalse(result.success());
        assertEquals("请填写裁定理由", result.message());
        assertNull(adjudications.lastDecision);
    }

    @Test
    void decideRejectsNonArbiter() {        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-other", TaskStatus.STRUCTURED_PENDING, "d1");

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));

        assertFalse(result.success());
        assertEquals("只有本任务仲裁员可以裁定", result.message());
        assertNull(adjudications.lastDecision);
    }

    @Test
    void decideRejectsDuplicateConflictInSameRound() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        adjudications.decisionsByRound = List.of(decision("d1", "t1", "d1", "r1", "u-arb"));

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));

        assertTrue(result.success());
        assertNotNull(adjudications.lastUpdatedDecision);
        assertNull(adjudications.lastDecision);
    }

    @Test
    void decideUpdatesExpertSuspendedDecisionInsteadOfInserting() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        adjudications.decisionsByRound = List.of(new AdjudicationRecord(
                "dec-d1", "t1", "d1", RoundType.STRUCTURED, "r1", "d1", "标签选择", "P4",
                "SM", "SF", "提交专家", "专家裁定", "u-arb", NOW, null, null, null, "等专家意见", null));
        adjudications.questions.put("q-rep", new ExpertQuestion("q-rep", "t1", "d1", "d1", "u-exp",
                "指南条款：3.2", QuestionStatus.REPLIED, NOW.minusHours(1), NOW));
        adjudications.lastReply = new ExpertReply("rep-1", "q-rep", "u-exp", "应为 SM", NOW);

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "专家已回复", "rep-1"));

        assertTrue(result.success());
        // 不允许新增第二条记录，只能更新被挂起的旧记录。
        assertNull(adjudications.lastDecision);
        AdjudicationRecord updated = adjudications.lastUpdatedDecision;
        assertNotNull(updated);
        assertEquals("dec-d1", updated.decisionId());
        assertEquals("认可甲", updated.method());
        assertEquals("SM", updated.result());
        assertEquals("专家已回复", updated.reason());
        assertEquals("rep-1", updated.expertReplyId());
        assertEquals("u-arb", updated.arbiterId());
    }

    @Test
    void decideUpdatesOnlyExpertSuspendedDecisionNotEffectiveOne() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        adjudications.decisionsByRound = List.of(decision("d1", "t1", "d1", "r1", "u-arb"));

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));

        assertTrue(result.success());
        assertNotNull(adjudications.lastUpdatedDecision);
    }

    @Test
    void decideMapsConcurrentDuplicateToClearMessage() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        adjudications.saveDecisionError = new DataConflictException("该冲突已经裁定");

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));

        assertFalse(result.success());
        assertEquals("该冲突已经裁定", result.message());
        assertNull(adjudications.lastDecision);
    }

    @Test
    void decideRejectsConfirmedTaskAsReadOnly() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.CONFIRMED, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));

        assertFalse(result.success());
        assertTrue(result.message().contains("任务已确认"));
        assertTrue(result.message().contains("只读"));
        assertNull(adjudications.lastDecision);
    }

    @Test
    void askExpertIsIdempotentForPendingConflict() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        adjudications.questions.put("q-old", new ExpertQuestion("q-old", "t1", "d1", "d1", "u-exp",
                "指南条款：3.2", QuestionStatus.PENDING, NOW, null));

        AppResult<ExpertQuestionCreated> result = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指南3.2", "标签选择", "甲SM/乙SF", "u-exp", "疑难"));

        assertTrue(result.success());
        assertEquals("q-old", result.data().questionId());
        assertEquals("该冲突已有待回复的专家问题", result.message());
        assertEquals(0, adjudications.questionSaves);
    }

    @Test
    void askExpertSnapshotsRoundDocumentAndRangeContext() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);

        AppResult<ExpertQuestionCreated> result = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "i-0-4", "3.2", "标签选择", "甲SM/乙SF", "u-exp", "疑难",
                        "d1", RoundType.STRUCTURED, 0, 4, "甲乙"));

        assertTrue(result.success());
        ExpertQuestion saved = adjudications.lastQuestion;
        assertNotNull(saved);
        assertEquals("r1", saved.roundId());
        assertEquals("d1", saved.documentId());
        assertEquals(0, saved.conflictStart());
        assertEquals(4, saved.conflictEnd());
        assertEquals("甲乙", saved.conflictText());
        assertEquals("任务", saved.taskNameSnapshot());
        assertEquals("测试文书", saved.documentTitleSnapshot());
        assertEquals("3.2", saved.guideClause());
    }

    @Test
    void askExpertRejectsConflictOutsideCurrentRound() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "GF")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "SM")));
        intervalRule.result = new IntervalResult(66.7, 33.3, List.of(new IntervalBlock(2, 3, "丙",
                List.of(new IntervalCell("a1", "刘标注", "GF", true, 2, 3),
                        new IntervalCell("a2", "陈标注", "SM", true, 2, 3)))));

        AppResult<ExpertQuestionCreated> result = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "i-9-10", "3.2", "标签选择", "甲SM/乙SF", "u-exp", "疑难",
                        "d1", RoundType.STRUCTURED, 9, 10, "庚辛"));

        assertFalse(result.success());
        assertTrue(result.message().contains("冲突不属于当前轮次"));
        assertNull(adjudications.lastQuestion);
    }

    @Test
    void askExpertIsIdempotentWithinSameRound() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        adjudications.questions.put("q-old", new ExpertQuestion("q-old", "t1", "d1", "i-0-4",
                "u-exp", "问题", QuestionStatus.PENDING, NOW, null,
                "r1", 0, 4, "甲乙", "任务", "测试文书", null));

        AppResult<ExpertQuestionCreated> result = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "i-0-4", "3.2", "标签选择", "甲SM/乙SF", "u-exp", "疑难",
                        "d1", RoundType.STRUCTURED, 0, 4, "甲乙"));

        assertTrue(result.success());
        assertEquals("q-old", result.data().questionId());
        assertEquals("该冲突已有待回复的专家问题", result.message());
        assertEquals(0, adjudications.questionSaves);
    }

    @Test
    void askExpertIgnoresPendingQuestionOfAnotherRound() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        adjudications.questions.put("q-old", new ExpertQuestion("q-old", "t1", "d1", "i-0-4",
                "u-exp", "问题", QuestionStatus.PENDING, NOW, null,
                "r0", 0, 4, "甲乙", "任务", "测试文书", null));

        AppResult<ExpertQuestionCreated> result = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "i-0-4", "3.2", "标签选择", "甲SM/乙SF", "u-exp", "疑难",
                        "d1", RoundType.STRUCTURED, 0, 4, "甲乙"));

        assertTrue(result.success());
        assertEquals("q-1", result.data().questionId());
        assertEquals(1, adjudications.questionSaves);
        assertEquals("r1", adjudications.lastQuestion.roundId());
    }

    @Test
    void expertInboxDefaultsToPendingAndSupportsAll() {
        login("u-exp", IdentityType.EXPERT);
        adjudications.expertQuestions = new PageResult<>(List.of(question("q1", "u-exp")), 1, 1, 20);

        AppResult<PageResult<ExpertQuestionView>> defaults =
                service.expertQuestions("cred", null, null, null);

        assertTrue(defaults.success());
        assertEquals(QuestionStatus.PENDING, adjudications.lastExpertQuestionStatus);
        assertEquals(1, adjudications.lastExpertQuestionPage);
        assertEquals(20, adjudications.lastExpertQuestionSize);

        service.expertQuestions("cred", "ALL", 2, 10);

        assertNull(adjudications.lastExpertQuestionStatus);
        assertEquals(2, adjudications.lastExpertQuestionPage);
        assertEquals(10, adjudications.lastExpertQuestionSize);
    }

    @Test
    void taskExpertQuestionsExposeContextAndStatusLabel() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        adjudications.expertQuestionsByTask = List.of(new ExpertQuestion(
                "q1", "t1", "d1", "i-2-3", "u-exp", "问题", QuestionStatus.REPLIED,
                NOW.minusHours(1), NOW, "r1", 2, 3, "丙", "任务", "测试文书", "3.2"));
        adjudications.lastReply = new ExpertReply("rep-9", "q1", "u-exp", "答案", NOW);

        AppResult<List<ExpertQuestionView>> result = service.expertQuestionsByTask("cred", "t1", null);

        assertTrue(result.success());
        ExpertQuestionView view = result.data().get(0);
        assertEquals("任务", view.taskName());
        assertEquals("测试文书", view.documentTitle());
        assertEquals(2, view.start());
        assertEquals(3, view.end());
        assertEquals("丙", view.conflictText());
        assertEquals("3.2", view.guideClause());
        assertEquals("已回复", view.statusLabel());
        assertEquals("rep-9", view.replyId());
        assertEquals("i-2-3", view.conflictLabel());
    }

    @Test
    void intervalConflictsMarksWaitingExpertAndQuestionId() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "GF")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "SM")));
        intervalRule.result = new IntervalResult(66.7, 33.3, List.of(new IntervalBlock(2, 3, "丙",
                List.of(new IntervalCell("a1", "刘标注", "GF", true, 2, 3),
                        new IntervalCell("a2", "陈标注", "SM", true, 2, 3)))));
        adjudications.questions.put("q1", new ExpertQuestion("q1", "t1", "d1", "i-2-3",
                "u-exp", "问题", QuestionStatus.PENDING, NOW, null,
                "r1", 2, 3, "丙", "任务", "测试文书", null));

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertTrue(result.success());
        var conflict = result.data().conflicts().get(0);
        assertEquals("WAITING_EXPERT", conflict.expertStatus());
        assertEquals("q1", conflict.expertQuestionId());
    }

    @Test
    void intervalConflictsMarksRepliedExpert() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "GF")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "SM")));
        intervalRule.result = new IntervalResult(66.7, 33.3, List.of(new IntervalBlock(2, 3, "丙",
                List.of(new IntervalCell("a1", "刘标注", "GF", true, 2, 3),
                        new IntervalCell("a2", "陈标注", "SM", true, 2, 3)))));
        adjudications.questions.put("q1", new ExpertQuestion("q1", "t1", "d1", "i-2-3",
                "u-exp", "问题", QuestionStatus.REPLIED, NOW, NOW,
                "r1", 2, 3, "丙", "任务", "测试文书", null));

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertTrue(result.success());
        var conflict = result.data().conflicts().get(0);
        assertEquals("REPLIED", conflict.expertStatus());
        assertEquals("q1", conflict.expertQuestionId());
    }

    @Test
    void askExpertCreatesNewQuestionWhenPreviousReplied() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        adjudications.questions.put("q-old", new ExpertQuestion("q-old", "t1", "d1", "d1", "u-exp",
                "指南条款：3.2", QuestionStatus.REPLIED, NOW, NOW));

        AppResult<ExpertQuestionCreated> result = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指南3.2", "标签选择", "甲SM/乙SF", "u-exp", "疑难"));

        assertTrue(result.success());
        assertEquals("q-1", result.data().questionId());
        assertEquals(1, adjudications.questionSaves);
    }

    @Test
    void expertQuestionsByTaskReturnsAllQuestionsAndReplies() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        adjudications.expertQuestionsByTask = List.of(new ExpertQuestion("q1", "t1", "d1", "d1",
                "u-exp", "指南条款：3.2\n冲突标签：标签选择", QuestionStatus.REPLIED,
                NOW.minusHours(1), NOW));
        adjudications.lastReply = new ExpertReply("rep-1", "q1", "u-exp", "应为 SM", NOW);

        AppResult<List<ExpertQuestionView>> result = service.expertQuestionsByTask("cred", "t1", null);

        assertTrue(result.success());
        assertEquals(1, result.data().size());
        ExpertQuestionView view = result.data().get(0);
        assertEquals("q1", view.questionId());
        assertEquals("d1", view.conflictId());
        assertEquals("标签选择", view.conflictLabel());
        assertEquals(QuestionStatus.REPLIED, view.status());
        assertEquals("应为 SM", view.replyContent());
        assertEquals("rep-1", view.replyId());
        assertEquals(NOW, view.repliedAt());
        assertEquals("t1", adjudications.lastTaskExpertQuestionTaskId);
        assertNull(adjudications.lastTaskExpertQuestionStatus);
    }

    @Test
    void expertQuestionsByTaskFiltersStatusAndRejectsNonArbiter() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        adjudications.expertQuestionsByTask = List.of(
                new ExpertQuestion("q1", "t1", "d1", "d1", "u-exp", "问题",
                        QuestionStatus.PENDING, NOW, null),
                new ExpertQuestion("q2", "t1", "d1", "d2", "u-exp", "问题",
                        QuestionStatus.REPLIED, NOW, NOW));

        AppResult<List<ExpertQuestionView>> filtered =
                service.expertQuestionsByTask("cred", "t1", "PENDING");

        assertTrue(filtered.success());
        assertEquals(1, filtered.data().size());
        assertEquals("q1", filtered.data().get(0).questionId());
        assertEquals(QuestionStatus.PENDING, adjudications.lastTaskExpertQuestionStatus);

        task("t2", "u-other", TaskStatus.STRUCTURED_PENDING, "d1");
        AppResult<List<ExpertQuestionView>> denied =
                service.expertQuestionsByTask("cred", "t2", null);

        assertFalse(denied.success());
        assertEquals("只有本任务仲裁员可以裁定", denied.message());
    }

    @Test
    void askExpertSavesQuestion() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);

        AppResult<ExpertQuestionCreated> result = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指南3.2", "标签选择", "甲SM/乙SF", "u-exp", "疑难"));

        assertTrue(result.success());
        assertEquals("q-1", result.data().questionId());
        ExpertQuestion saved = adjudications.lastQuestion;
        assertNotNull(saved);
        assertEquals("t1", saved.taskId());
        assertEquals("d1", saved.documentId());
        assertEquals("u-exp", saved.expertId());
        assertEquals(QuestionStatus.PENDING, saved.status());
        assertTrue(saved.content().contains("指南3.2"));
    }

    @Test
    void askExpertRequiresGuideClauseOrConflictLabel() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<ExpertQuestionCreated> result = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "  ", "", "甲SM/乙SF", "u-exp", null));

        assertFalse(result.success());
        assertTrue(result.message().contains("指南条款或冲突标签"));
        assertNull(adjudications.lastQuestion);
    }

    @Test
    void askExpertRejectsConfirmedTask() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.CONFIRMED, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<ExpertQuestionCreated> result = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指南3.2", "标签选择", "甲SM/乙SF", "u-exp", "疑难"));

        assertFalse(result.success());
        assertTrue(result.message().contains("只读"));
        assertNull(adjudications.lastQuestion);
    }

    @Test
    void expertQuestionsRequiresExpertAndFiltersBySelf() {
        login("u-exp", IdentityType.EXPERT);
        adjudications.expertQuestions = new PageResult<>(List.of(question("q1", "u-exp")), 1, 1, 20);

        AppResult<PageResult<ExpertQuestionView>> result = service.expertQuestions("cred", "PENDING", null, null);

        assertTrue(result.success());
        assertEquals(1, result.data().records().size());
        assertEquals("u-exp", adjudications.lastExpertQuestionExpertId);
        assertEquals(QuestionStatus.PENDING, adjudications.lastExpertQuestionStatus);
        assertEquals(1, adjudications.lastExpertQuestionPage);
        assertEquals(20, adjudications.lastExpertQuestionSize);
    }

    @Test
    void expertQuestionsRejectsArbiter() {
        login("u-arb", IdentityType.ARBITER);

        AppResult<PageResult<ExpertQuestionView>> result = service.expertQuestions("cred", null, 1, 20);

        assertFalse(result.success());
        assertEquals("只有领域专家可以回复问题", result.message());
    }

    @Test
    void replyExpertSavesReplyAndUpdatesStatus() {
        login("u-exp", IdentityType.EXPERT);
        adjudications.questions.put("q1", question("q1", "u-exp"));

        AppResult<String> result = service.replyExpert("cred",
                new ExpertReplyCommand("q1", "应为SM", "依据指南", true, false));

        assertTrue(result.success());
        assertEquals("rep-1", result.data());
        ExpertReply reply = adjudications.lastReply;
        assertNotNull(reply);
        assertEquals("q1", reply.questionId());
        assertEquals("u-exp", reply.expertId());
        assertTrue(reply.content().contains("应为SM"));
        assertEquals(QuestionStatus.REPLIED, adjudications.lastQuestionStatus);
    }

    @Test
    void replyExpertRejectsBlankContent() {
        login("u-exp", IdentityType.EXPERT);
        adjudications.questions.put("q1", question("q1", "u-exp"));

        AppResult<String> result = service.replyExpert("cred",
                new ExpertReplyCommand("q1", "   ", "", false, false));

        assertFalse(result.success());
        assertEquals("请填写回复内容", result.message());
        assertNull(adjudications.lastReply);
    }

    @Test
    void replyExpertRejectsAlreadyRepliedQuestion() {
        login("u-exp", IdentityType.EXPERT);
        adjudications.questions.put("q1",
                new ExpertQuestion("q1", "t1", "d1", "d1", "u-exp", "问题",
                        QuestionStatus.REPLIED, NOW, NOW));

        AppResult<String> result = service.replyExpert("cred",
                new ExpertReplyCommand("q1", "应为SM", "依据指南", false, false));

        assertFalse(result.success());
        assertTrue(result.message().contains("请勿重复提交"));
        assertNull(adjudications.lastReply);
    }

    @Test
    void replyExpertMapsConcurrentDuplicateToClearMessage() {
        login("u-exp", IdentityType.EXPERT);
        adjudications.questions.put("q1", question("q1", "u-exp"));
        adjudications.saveExpertReplyError =
                new DataConflictException("该问题已回复或专家不匹配，请勿重复提交");

        AppResult<String> result = service.replyExpert("cred",
                new ExpertReplyCommand("q1", "应为SM", "依据指南", false, false));

        assertFalse(result.success());
        assertTrue(result.message().contains("请勿重复提交"));
    }

    @Test
    void replyExpertRejectsOtherExpert() {
        login("u-exp", IdentityType.EXPERT);
        adjudications.questions.put("q1", question("q1", "u-other"));

        AppResult<String> result = service.replyExpert("cred",
                new ExpertReplyCommand("q1", "应为SM", "依据指南", false, false));

        assertFalse(result.success());
        assertEquals("只有被指定的专家可以回复", result.message());
        assertNull(adjudications.lastReply);
    }

    @Test
    void replyExpertNotifiesAskingArbiter() {
        login("u-exp", IdentityType.EXPERT);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        adjudications.questions.put("q1", new ExpertQuestion("q1", "t1", "d1", "i-0-4",
                "u-exp", "指南条款：3.2", QuestionStatus.PENDING, NOW, null,
                "r1", 0, 4, "甲乙", "任务", "测试文书", "3.2"));

        AppResult<String> result = service.replyExpert("cred",
                new ExpertReplyCommand("q1", "应为SM", "依据指南", false, false));

        assertTrue(result.success());
        assertEquals("rep-1", result.data());
        assertEquals(1, notifications.calls);
        assertEquals("u-arb", notifications.receiverId);
        assertEquals("EXPERT_REPLY", notifications.type);
        assertTrue(notifications.content.contains("任务"));
        assertTrue(notifications.content.contains("测试文书"));
        assertTrue(notifications.content.contains("区间 [0, 4)"));
        assertTrue(notifications.content.contains("应为SM"));
        assertTrue(notifications.content.contains("定位：/arbiter/decide?taskId=t1&documentId=d1"));
    }

    @Test
    void replyExpertDoesNotFailWhenArbiterMissing() {
        login("u-exp", IdentityType.EXPERT);
        adjudications.questions.put("q1", question("q1", "u-exp"));

        AppResult<String> result = service.replyExpert("cred",
                new ExpertReplyCommand("q1", "应为SM", "依据指南", false, false));

        assertTrue(result.success());
        assertEquals(0, notifications.calls);
    }

    @Test
    void reviewDiagramSavesReview() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.diagrams.put("dg1", new Diagram("dg1", "rel1", List.of("P1"), List.of("P1->n1"), "{}", 1, null, "u", NOW));
        annotations.diagramRounds.put("dg1", "r1");

        AppResult<Void> result = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg1", true, List.of()));

        assertTrue(result.success());
        DiagramReview review = adjudications.lastReview;
        assertNotNull(review);
        assertEquals("通过", review.result());
        assertEquals("u-arb", review.reviewerId());
        assertEquals(1, diagramRule.checkCalls);
    }

    @Test
    void reviewDiagramReturnedUnlocksAnnotatorSubmission() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.diagrams.put("dg1",
                new Diagram("dg1", "rel1", List.of("P1"), List.of("P1->n1"), "{}", 1, null, "a1", NOW));
        annotations.diagramRounds.put("dg1", "r1");
        annotations.submissions = List.of(new Submission("s1", "t1", "d1", RoundType.STRUCTURED,
                "r1", "a1", NOW, "v1", "{}",
                com.seii.legal.common.enums.SubmissionStatus.SUBMITTED, null));

        AppResult<Void> result = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg1", false,
                        List.of(new DiagramError("n1", "符号错误", "应为实心圆"))));

        assertTrue(result.success(), result.message());
        assertEquals("s1", annotations.lastReturnedSubmissionId);
        assertEquals(com.seii.legal.common.enums.SubmissionStatus.RETURNED,
                annotations.lastSubmissionStatus);
        assertTrue(events.stream().anyMatch(event -> "DIAGRAM_RETURNED".equals(event.type())
                && event.content().contains("定位：/annotate?taskId=t1&documentId=d1")));
    }

    @Test
    void reviewDiagramRejectsDiagramFromAnotherDocumentOrRound() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        round("r2", "t1", "d2", RoundType.STRUCTURED);
        annotations.diagrams.put("dg-other-doc",
                new Diagram("dg-other-doc", "rel2", List.of("P1"), List.of("P1->n1"), "{}", 1, null, "u", NOW));
        annotations.diagramRounds.put("dg-other-doc", "r2");

        AppResult<Void> result = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg-other-doc", true, List.of()));

        assertFalse(result.success());
        assertEquals("图示不属于当前任务或文书，无法审查", result.message());
        assertNull(adjudications.lastReview);
    }

    @Test
    void reviewDiagramRejectsDiagramFromAnotherTask() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        task("t2", "u-arb", TaskStatus.STRUCTURED_PENDING, "d9");
        round("r9", "t2", "d9", RoundType.STRUCTURED);
        annotations.diagrams.put("dg-foreign",
                new Diagram("dg-foreign", "rel9", List.of("P1"), List.of("P1->n1"), "{}", 1, null, "u", NOW));
        annotations.diagramRounds.put("dg-foreign", "r9");

        AppResult<Void> result = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg-foreign", true, List.of()));

        assertFalse(result.success());
        assertEquals("图示不属于当前任务或文书，无法审查", result.message());
        assertNull(adjudications.lastReview);
    }

    @Test
    void reviewDiagramRejectsConfirmedTaskAsReadOnly() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.CONFIRMED, "d1");
        annotations.diagrams.put("dg1", new Diagram("dg1", "rel1", List.of("P1"), List.of("P1->n1"), "{}", 1, null, "u", NOW));

        AppResult<Void> result = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg1", true, List.of()));

        assertFalse(result.success());
        assertTrue(result.message().contains("只读"));
        assertNull(adjudications.lastReview);
    }

    @Test
    void reviewDiagramRequiresDiagram() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");

        AppResult<Void> result = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "", true, List.of()));

        assertFalse(result.success());
        assertEquals("未生成可审查的图示", result.message());
        assertNull(adjudications.lastReview);
    }

    @Test
    void reviewDiagramRejectsPassedWhenConsistencyFails() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.diagrams.put("dg1", new Diagram("dg1", "rel1", List.of("P1"), List.of("P1->n1"), "{}", 1, null, "u", NOW));
        annotations.diagramRounds.put("dg1", "r1");
        diagramRule.consistency = List.of("符号错误");

        AppResult<Void> result = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg1", true, List.of(new DiagramError("n1", "符号错误", "应为实心圆"))));

        assertFalse(result.success());
        assertTrue(result.message().contains("符号错误"));
        assertNull(adjudications.lastReview);
    }

    @Test
    void reviewDiagramResolvesPersistedDiagramForTemporaryId() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.diagrams.put("dg-real",
                new Diagram("dg-real", "rel1", List.of("P1"), List.of("P1->n1"), "{}", 1, null, "u", NOW));

        AppResult<Void> result = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg1", true, List.of()));

        assertTrue(result.success());
        assertNotNull(adjudications.lastReview);
        assertEquals("dg-real", adjudications.lastReview.diagramId());
    }

    @Test
    void reviewDiagramFailsClearlyWhenNoPersistedDiagram() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<Void> result = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg1", true, List.of()));

        assertFalse(result.success());
        assertEquals("未生成可审查的图示", result.message());
        assertNull(adjudications.lastReview);
    }

    @Test
    void decideAdvancesCuttingStageAndFallsBackFromClosedRound() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.CUTTING_PENDING, List.of("d1"),
                new TaskWorkflow("FULL", true, true, true, true));
        round("r-cut", "t1", "d1", RoundType.CUTTING);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.CUTTING, "r-cut", "a1", "{\"segments\":[]}"),
                submission("s2", "t1", "d1", RoundType.CUTTING, "r-cut", "a2", "{\"segments\":[]}"));
        annotations.unifiedCutsByRound.put("r-cut", new CutVersion("cut-unified", "t1", "d1", null,
                RoundType.CUTTING, "r-cut", List.of("2"), List.of("P1", "P2"), NOW));
        intervalRule.result = new IntervalResult(100.0, 0.0, List.of());

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.CUTTING, "c-1", "切分", "0:2",
                "切分 [0,2)", "", "选择 a1", "切分 [0,2)", "理由", null));

        assertTrue(result.success());
        // 单条裁定不再自动推进轮次，需显式提交本轮裁定
        assertEquals(TaskStatus.CUTTING_PENDING, tasks.tasks.get("t1").status());
        AppResult<Void> submitted = service.submitRound("cred",
                new RoundSubmitCommand("t1", "d1", RoundType.CUTTING));
        assertTrue(submitted.success());
        assertEquals(TaskStatus.CUTTING_CONFIRMED, tasks.tasks.get("t1").status());
        assertTrue(tasks.findCurrentRound("t1", "d1", RoundType.CUTTING).isEmpty());
        assertTrue(tasks.findCurrentRound("t1", "d1", RoundType.STRUCTURED).isPresent());

    }

    @Test
    void submitCuttingRoundAdvancesWithExistingUnifiedCutAndExpertDecision() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        workflowTask("t1", "u-arb", TaskStatus.CUTTING_PENDING, List.of("d1"),
                new TaskWorkflow("FULL", true, true, true, true));
        round("r-cut", "t1", "d1", RoundType.CUTTING);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.CUTTING, "r-cut", "a1", "{\"segments\":[]}"),
                submission("s2", "t1", "d1", RoundType.CUTTING, "r-cut", "a2", "{\"segments\":[]}"));
        annotations.unifiedCutsByRound.put("r-cut", new CutVersion("cut-existing", "t1", "d1", null,
                RoundType.CUTTING, "r-cut", List.of("2"), List.of("P1", "P2"), NOW));
        intervalRule.result = new IntervalResult(50.0, 50.0, List.of(new IntervalBlock(0, 2, "甲乙",
                List.of(new IntervalCell("a1", "刘标注", "切分", true, 0, 2),
                        new IntervalCell("a2", "陈标注", "", false, null, null)))));
        adjudications.decisionsByRound = List.of(new AdjudicationRecord(
                "dec-i-0-2", "t1", "d1", RoundType.CUTTING, "r-cut", "i-0-2",
                "切分", "0:2", "切分 [0,2)", "", "按专家回复", "采用专家：乙的切分",
                "u-arb", NOW, null, null, null, "按专家回复裁定", "rep-1"));

        AppResult<Void> submitted = service.submitRound("cred",
                new RoundSubmitCommand("t1", "d1", RoundType.CUTTING));

        assertTrue(submitted.success());
        assertEquals(TaskStatus.CUTTING_CONFIRMED, tasks.tasks.get("t1").status());
        assertTrue(tasks.isRoundSubmitted("r-cut"));
        assertTrue(tasks.findCurrentRound("t1", "d1", RoundType.CUTTING).isEmpty());
        assertTrue(tasks.findCurrentRound("t1", "d1", RoundType.STRUCTURED).isPresent());
    }

    @Test
    void submitStructuredRoundStaysFrozenWithoutWithdrawCapability() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", annotationJson("SF", "SM")),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", annotationJson("SF", "GF")));
        intervalRule.result = new IntervalResult(100.0, 0.0, List.of());

        AppResult<Void> submitted = service.submitRound("cred",
                new RoundSubmitCommand("t1", "d1", RoundType.STRUCTURED));
        assertTrue(submitted.success());
        assertTrue(tasks.isRoundSubmitted("r1"));

        AppResult<IntervalConflictList> frozen = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));
        assertTrue(frozen.success());
        assertTrue(frozen.data().roundSubmitted());
        AppResult<Void> blocked = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "i-2-3", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));
        assertFalse(blocked.success());
        assertEquals("本轮裁定已提交，当前不可修改", blocked.message());

        // 提交后的结构化轮保持冻结；重复提交幂等且不会解除冻结状态。
        AppResult<Void> repeat = service.submitRound("cred",
                new RoundSubmitCommand("t1", "d1", RoundType.STRUCTURED));
        assertTrue(repeat.success());
        assertTrue(tasks.isRoundSubmitted("r1"));
        AppResult<IntervalConflictList> stillFrozen = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));
        assertTrue(stillFrozen.success());
        assertTrue(stillFrozen.data().roundSubmitted());
    }

    @Test
    void submitStructuredRoundRejectsEmptySubmissions() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of();

        AppResult<Void> result = service.submitRound("cred",
                new RoundSubmitCommand("t1", "d1", RoundType.STRUCTURED));

        assertFalse(result.success());
        assertEquals("本轮尚有标注员未提交或提交已被退回，暂不能提交", result.message());
        assertFalse(tasks.isRoundSubmitted("r1"));
    }

    @Test
    void decideRejectsUnknownExpertReply() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", "missing-reply"));

        assertFalse(result.success());
        assertEquals("专家回复不存在，请刷新后重新裁定", result.message());
        assertNull(adjudications.lastDecision);
        assertNull(adjudications.lastUpdatedDecision);
    }

    @Test
    void decideRejectsExpertReplyFromOtherConflict() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        adjudications.questions.put("q-other", new ExpertQuestion("q-other", "t1", "d1", "d2",
                "u-exp", "问题", QuestionStatus.REPLIED, NOW.minusHours(1), NOW));
        adjudications.lastReply = new ExpertReply("rep-other", "q-other", "u-exp", "回复", NOW);

        AppResult<Void> result = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", "rep-other"));

        assertFalse(result.success());
        assertEquals("专家回复不属于该冲突，请刷新后重新裁定", result.message());
        assertNull(adjudications.lastDecision);
    }

    @Test
    void intervalConflictsMarksCrossRowValueAsNonDefault() {
        login("u-arb", IdentityType.ARBITER);
        annotator("a1", "刘标注");
        annotator("a2", "陈标注");
        task("t1", "u-arb", TaskStatus.CUTTING_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.CUTTING);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.CUTTING, "r1", "a1", annotationJson("", "")),
                submission("s2", "t1", "d1", RoundType.CUTTING, "r1", "a2", annotationJson("", "")));
        intervalRule.result = new IntervalResult(50.0, 50.0, List.of(new IntervalBlock(2, 3, "丙",
                List.of(new IntervalCell("a1", "刘标注", null, true, 0, 3),
                        new IntervalCell("a2", "陈标注", null, true, 2, 3)))));

        AppResult<IntervalConflictList> result = service.intervalConflicts("cred",
                new IntervalConflictQuery("t1", "d1", RoundType.CUTTING, List.of()));

        assertTrue(result.success());
        var conflict = result.data().conflicts().get(0);
        assertEquals("i-2-3", conflict.conflictId());
        assertTrue(conflict.values().get(0).crossRow());
        assertEquals("覆盖更大区间 [0,3)", conflict.values().get(0).value());
        assertFalse(conflict.values().get(1).crossRow());
        assertEquals("切分 [2,3)", conflict.values().get(1).value());
    }

    @Test
    void unifiedCutRejectsSourceWithoutSubmissionOrCutVersion() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.CUTTING_PENDING, List.of("d1"),
                new TaskWorkflow("FULL", true, true, true, true));
        round("r1", "t1", "d1", RoundType.CUTTING);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.CUTTING, "r1", "a1",
                        annotationJson("", "")));

        AppResult<UnifiedCutView> result = service.unifiedCut("cred",
                new UnifiedCutCommand("t1", "d1", "a2"));

        assertFalse(result.success());
        assertTrue(result.message().contains("可选来源"));
        assertTrue(annotations.savedCuts.isEmpty());
    }

    @Test
    void documentReadinessMarksEmptyStructuredRoundNotReady() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("DIRECT_STRUCTURED", false, true, false, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertTrue(result.success());
        DocumentReadinessView doc = result.data().documents().get(0);
        assertEquals("STRUCTURED", doc.stage());
        assertFalse(doc.structuredReady());
        assertTrue(doc.blockers().contains("标注尚未完成"));
        assertFalse(result.data().ready());
    }

    @Test
    void finalVersionReturnsCurrentRoundFinalVersion() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.CONFIRMED, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        adjudications.finalVersion = Optional.of(new FinalVersion(
                "fv1", "t1", "d1", "r1", VersionType.FINAL, "c1", "e1", "rel1", "dg1",
                "v1", "u-arb", NOW, "CONFIRMED"));

        AppResult<FinalVersionView> result = service.finalVersion("cred", new FinalQuery("t1", "d1"));

        assertTrue(result.success());
        assertEquals("c1", result.data().content().cutVersionId());
        assertEquals("dg1", result.data().content().diagramId());
        assertEquals("v1", result.data().guideVersion());
        assertEquals("CONFIRMED", result.data().status());
        assertEquals(List.of("查看最终版本"), result.allowedActions());
    }

    @Test
    void finalVersionMissingFails() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<FinalVersionView> result = service.finalVersion("cred", new FinalQuery("t1", "d1"));

        assertFalse(result.success());
        assertEquals("最终版本不存在", result.message());
    }

    @Test
    void finalConfirmSavesFinalVersionAndConfirmsTask() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        annotations.unifiedCutsByRound.put("r1", unifiedCut("c1", "d1", "r1"));
        annotations.latestElementVersion = Optional.of("e1");
        annotations.latestRelationVersion = Optional.of("rel1");
        annotations.diagramByRelationVersion = Optional.of(
                new Diagram("dg1", "rel1", List.of(), List.of(), "{}", 1, null, "u", NOW));
        adjudications.decisionsByRound = List.of(decision("d1", "t1", "d1", "r1", "u-arb"));
        adjudications.reviews = List.of(new DiagramReview("rv1", "t1", "d1", "dg1",
                "u-arb", NOW, "通过", List.of()));
        tasks.submittedRounds.add("r1");

        AppResult<Void> result = service.finalConfirm("cred", new FinalConfirmCommand("t1", "d1"));

        assertTrue(result.success());
        FinalVersion saved = adjudications.lastFinalVersion;
        assertNotNull(saved);
        assertEquals(VersionType.FINAL, saved.versionType());
        assertEquals("r1", saved.roundId());
        assertEquals("c1", saved.cutVersionId());
        assertEquals("e1", saved.elementVersionId());
        assertEquals("rel1", saved.relationVersionId());
        assertEquals("dg1", saved.diagramId());
        assertEquals("u-arb", saved.confirmedBy());
        assertEquals("t1", adjudications.confirmedTaskId);
        assertEquals("u-arb", adjudications.confirmedBy);
        assertEquals(List.of("查看最终版本"), result.allowedActions());
        assertTrue(events.stream().anyMatch(event -> "TASK_CONFIRMED".equals(event.type())
                && event.content().contains("定位：/task/progress?taskId=t1&documentId=d1")));
    }

    @Test
    void finalConfirmRejectsWhenIncomplete() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<Void> result = service.finalConfirm("cred", new FinalConfirmCommand("t1", "d1"));

        assertFalse(result.success());
        assertTrue(result.message().startsWith("存在未完成项："));
        assertTrue(result.message().contains("本轮没有提交"));
        assertNull(adjudications.lastFinalVersion);
        assertNull(adjudications.confirmedTaskId);
    }

    @Test
    void finalConfirmRejectsNonArbiter() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-other", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<Void> result = service.finalConfirm("cred", new FinalConfirmCommand("t1", "d1"));

        assertFalse(result.success());
        assertEquals("只有本任务最终审查人可以执行图示审查或最终确认", result.message());
    }

    @Test
    void finalReadinessReportsEveryBlockingItem() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("FULL", true, true, true, true));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        rule.classify = List.of(
                diff("P1"), diff("P2"), diff("P3"));
        intervalRule.result = new IntervalResult(0.0, 100.0, List.of(
                new IntervalBlock(0, 1, "A", List.of()),
                new IntervalBlock(1, 2, "B", List.of()),
                new IntervalBlock(2, 3, "C", List.of())));

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertTrue(result.success());
        FinalReadinessView view = result.data();
        assertEquals("t1", view.taskId());
        assertEquals("任务", view.taskName());
        assertEquals("STRUCTURED_PENDING", view.status());
        assertTrue(view.workflow().cuttingRequired());
        assertFalse(view.ready());
        assertEquals(1, view.documents().size());
        DocumentReadinessView doc = view.documents().get(0);
        assertEquals("d1", doc.documentId());
        assertEquals("测试文书", doc.documentTitle());
        assertTrue(doc.cuttingRequired());
        assertFalse(doc.unifiedCutReady());
        assertTrue(doc.arbitrationRequired());
        assertEquals(0, doc.decidedCount());
        assertEquals(3, doc.undecidedCount());
        assertFalse(doc.arbitrationReady());
        assertTrue(doc.diagramReviewRequired());
        assertFalse(doc.diagramReviewPassed());
        assertFalse(doc.finalVersionReady());
        assertEquals(List.of("统一切分尚未确认", "存在未裁定冲突", "图示尚未审查", "最终版本尚未生成"),
                doc.blockers());
    }

    @Test
    void finalReadinessRequiresEveryCurrentConflictDecision() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("FULL", true, true, true, true));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        intervalRule.result = new IntervalResult(50.0, 50.0, List.of(
                new IntervalBlock(0, 1, "A", List.of()),
                new IntervalBlock(1, 2, "B", List.of())));
        annotations.unifiedCutsByRound.put("r1", unifiedCut("c1", "d1", "r1"));
        adjudications.decisionsByRoundMap.put("r1",
                List.of(decision("i-0-1", "t1", "d1", "r1", "u-arb")));
        adjudications.reviewsByDocument.put("t1:d1",
                List.of(new DiagramReview("rv1", "t1", "d1", "dg1", "u-arb", NOW, "通过", List.of())));
        adjudications.finalVersions.put("t1:d1", finalVersion("d1", "r1", null));

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertTrue(result.success());
        DocumentReadinessView doc = result.data().documents().get(0);
        assertEquals(1, doc.decidedCount());
        assertEquals(1, doc.undecidedCount());
        assertFalse(doc.arbitrationReady());
        assertTrue(doc.blockers().contains("存在未裁定冲突"));
        assertFalse(result.data().ready());
    }

    @Test
    void finalReadinessSkipsDisabledSteps() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("DIRECT_STRUCTURED", false, true, false, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        rule.classify = List.of(diff("P1"));
        adjudications.finalVersions.put("t1:d1", finalVersion("d1", "r1", null));

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertTrue(result.success());
        FinalReadinessView view = result.data();
        assertTrue(view.ready());
        DocumentReadinessView doc = view.documents().get(0);
        assertFalse(doc.cuttingRequired());
        assertTrue(doc.unifiedCutReady());
        assertFalse(doc.arbitrationRequired());
        assertTrue(doc.arbitrationReady());
        assertEquals(0, doc.decidedCount());
        assertEquals(0, doc.undecidedCount());
        assertFalse(doc.diagramReviewRequired());
        assertTrue(doc.diagramReviewPassed());
        assertTrue(doc.finalVersionReady());
        assertTrue(doc.blockers().isEmpty());
    }

    @Test
    void finalReadinessBlocksWhenDecisionResultIsBlank() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("LIGHT", false, true, false, true));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        rule.classify = List.of(diff("P1"));
        intervalRule.result = new IntervalResult(0.0, 100.0,
                List.of(new IntervalBlock(0, 1, "A", List.of())));
        adjudications.decisionsByRound = List.of(new AdjudicationRecord("dec-x", "t1", "d1",
                RoundType.STRUCTURED, "r1", "d1", "标签选择", "P1", "SM", "SF", "认可甲", null,
                "u-arb", NOW, null, null, null, "理由", null));
        adjudications.finalVersions.put("t1:d1", finalVersion("d1", "r1", null));

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertTrue(result.success());
        DocumentReadinessView doc = result.data().documents().get(0);
        assertFalse(doc.arbitrationReady());
        assertEquals(0, doc.decidedCount());
        assertEquals(1, doc.undecidedCount());
        assertTrue(doc.blockers().contains("存在未裁定冲突"));
        assertFalse(result.data().ready());
    }

    @Test
    void finalReadinessUsesLatestDiagramReviewAfterReturn() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("DIRECT_STRUCTURED", false, true, true, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        // 先通过、后退回的审查记录：只能按最新一条判定。
        adjudications.reviewsByDocument.put("t1:d1", List.of(
                new DiagramReview("rv1", "t1", "d1", "dg1", "u-arb", NOW, "通过", List.of()),
                new DiagramReview("rv2", "t1", "d1", "dg1", "u-arb", NOW.plusMinutes(5),
                        "不通过", List.of("符号错误"))));

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertTrue(result.success());
        DocumentReadinessView doc = result.data().documents().get(0);
        assertTrue(doc.diagramReviewRequired());
        assertFalse(doc.diagramReviewPassed());
        assertTrue(doc.blockers().contains("图示审查未通过"));
        assertFalse(result.data().ready());
    }

    @Test
    void finalReadinessPassesWhenLatestDiagramReviewApproved() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("DIRECT_STRUCTURED", false, true, true, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        adjudications.reviewsByDocument.put("t1:d1", List.of(
                new DiagramReview("rv1", "t1", "d1", "dg1", "u-arb", NOW, "不通过", List.of("符号错误")),
                new DiagramReview("rv2", "t1", "d1", "dg1", "u-arb", NOW.plusMinutes(5),
                        "通过", List.of())));

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertTrue(result.success());
        DocumentReadinessView doc = result.data().documents().get(0);
        assertTrue(doc.diagramReviewPassed());
        assertFalse(doc.blockers().contains("图示审查未通过"));
        assertTrue(result.data().ready());
    }

    @Test
    void finalReadinessBlocksWhenExpertQuestionStillPending() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("LIGHT", false, true, false, true));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        intervalRule.result = new IntervalResult(50.0, 50.0,
                List.of(new IntervalBlock(0, 1, "A", List.of())));
        adjudications.decisionsByRound = List.of(new AdjudicationRecord(
                "dec-i-0-1", "t1", "d1", RoundType.STRUCTURED, "r1", "i-0-1", "区间标注", "0:1",
                "SM", "SF", "提交专家", "专家裁定", "u-arb", NOW, null, null, null, "等专家", null));
        adjudications.expertQuestionsByTask = List.of(new ExpertQuestion(
                "q1", "t1", "d1", "i-0-1", "u-exp", "问题", QuestionStatus.PENDING, NOW, null,
                "r1", 0, 1, "A", "任务", "文书", null));

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertTrue(result.success());
        DocumentReadinessView doc = result.data().documents().get(0);
        assertEquals(0, doc.decidedCount());
        assertEquals(1, doc.undecidedCount());
        assertFalse(doc.arbitrationReady());
        assertTrue(doc.blockers().contains("存在未裁定冲突"));
        assertTrue(doc.blockers().contains("专家问题尚未回复"));
        assertFalse(result.data().ready());
    }

    @Test
    void finalReadinessRejectsNonArbiter() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-other", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("FULL", true, true, true, true));

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertFalse(result.success());
        assertEquals("只有本任务最终审查人可以执行图示审查或最终确认", result.message());
    }

    @Test
    void unifiedCutCopiesSourceCutAndIsIdempotent() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("FULL", true, true, true, true));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        annotations.cuts.put("r1|a1", new CutVersion("c1", "t1", "d1", "a1",
                RoundType.STRUCTURED, "r1", List.of("0:2", "2:4"), List.of("P1", "P2"), NOW));

        AppResult<UnifiedCutView> result = service.unifiedCut("cred",
                new UnifiedCutCommand("t1", "d1", "a1"));

        assertTrue(result.success());
        assertEquals("a1", result.data().sourceAnnotatorId());
        assertEquals("a1", result.data().sourceName());
        assertNotNull(result.data().cutVersionId());
        assertEquals(1, annotations.savedCuts.size());
        CutVersion saved = annotations.savedCuts.get(0);
        assertNull(saved.annotatorId());
        assertEquals("t1", saved.taskId());
        assertEquals("d1", saved.documentId());
        assertEquals("r1", saved.roundId());
        assertEquals(RoundType.STRUCTURED, saved.round());
        assertEquals(List.of("0:2", "2:4"), saved.cutPoints());
        assertEquals(List.of("P1", "P2"), saved.paragraphIds());

        AppResult<UnifiedCutView> again = service.unifiedCut("cred",
                new UnifiedCutCommand("t1", "d1", "a1"));

        assertTrue(again.success());
        assertEquals("统一切分已存在", again.message());
        assertEquals(1, annotations.savedCuts.size());
    }

    @Test
    void unifiedCutUsesFirstValidSubmissionWhenSourceMissing() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("FULL", true, true, true, true));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"),
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"));
        annotations.cuts.put("r1|a2", new CutVersion("c2", "t1", "d1", "a2",
                RoundType.STRUCTURED, "r1", List.of("1:3"), List.of("P9"), NOW));

        AppResult<UnifiedCutView> result = service.unifiedCut("cred",
                new UnifiedCutCommand("t1", "d1", null));

        assertTrue(result.success());
        assertEquals("a2", result.data().sourceAnnotatorId());
        assertEquals(1, annotations.savedCuts.size());
        CutVersion saved = annotations.savedCuts.get(0);
        assertNull(saved.annotatorId());
        assertEquals(List.of("1:3"), saved.cutPoints());
    }

    @Test
    void unifiedCutSkipsWhenCuttingNotRequired() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("DIRECT_STRUCTURED", false, true, true, true));
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<UnifiedCutView> result = service.unifiedCut("cred",
                new UnifiedCutCommand("t1", "d1", null));

        assertTrue(result.success());
        assertEquals("当前任务不需要统一切分", result.message());
        assertTrue(annotations.savedCuts.isEmpty());
    }

    @Test
    void unifiedCutRejectsNonArbiter() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-other", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("FULL", true, true, true, true));

        AppResult<UnifiedCutView> result = service.unifiedCut("cred",
                new UnifiedCutCommand("t1", "d1", "a1"));

        assertFalse(result.success());
        assertEquals("只有本任务仲裁员可以裁定", result.message());
        assertTrue(annotations.savedCuts.isEmpty());
    }

    @Test
    void finalReadinessReadyWithoutFinalVersion() {
        login("u-arb", IdentityType.ARBITER);
        workflowTask("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, List.of("d1"),
                new TaskWorkflow("DIRECT_STRUCTURED", false, true, false, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "A"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "B"));
        tasks.submittedRounds.add("r1");

        AppResult<FinalReadinessView> result = service.finalReadiness("cred", "t1");

        assertTrue(result.success());
        FinalReadinessView view = result.data();
        // 最终版本是任务级确认的产物，未生成不影响 ready 与可确认性。
        assertTrue(view.ready());
        DocumentReadinessView doc = view.documents().get(0);
        assertFalse(doc.finalVersionReady());
        assertEquals(List.of("最终版本尚未生成"), doc.blockers());

        AppResult<Void> confirm = service.finalConfirmTask("cred",
                new FinalConfirmTaskCommand("t1"));

        assertTrue(confirm.success());
        assertEquals(1, adjudications.savedFinalVersions.size());
        assertEquals(1, adjudications.confirmCalls);
        FinalReadinessView after = service.finalReadiness("cred", "t1").data();
        assertTrue(after.ready());
        assertTrue(after.documents().get(0).finalVersionReady());
        assertTrue(after.documents().get(0).blockers().isEmpty());
    }

    @Test
    void expiredCredentialFails() {
        AppResult<IntervalConflictList> result = service.intervalConflicts("missing",
                new IntervalConflictQuery("t1", "d1", RoundType.STRUCTURED, List.of()));

        assertFalse(result.success());
        assertEquals("登录已失效，请重新登录", result.message());
    }

    @Test
    void returnRoundSubmissionsMarksReturnedClearsDecisionsAndReopensTask() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "{}"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "{}"));
        adjudications.decisionsByRound = List.of(decision("c1", "t1", "d1", "r1", "u-arb"));
        events.clear();

        AppResult<Void> result = service.returnRoundSubmissions("cred",
                new RoundReturnCommand("t1", "d1", RoundType.STRUCTURED,
                        List.of("a1", "a1"), "  图示有误  "));

        assertTrue(result.success(), result.message());
        assertEquals(List.of("查看标注进度"), result.allowedActions());
        assertEquals(List.of("s1"), annotations.returnedSubmissionIds);
        assertEquals("图示有误", annotations.returnReasons.get("s1"));
        Submission first = annotations.submissions.stream()
                .filter(item -> "s1".equals(item.submissionId())).findFirst().orElseThrow();
        Submission second = annotations.submissions.stream()
                .filter(item -> "s2".equals(item.submissionId())).findFirst().orElseThrow();
        assertEquals(com.seii.legal.common.enums.SubmissionStatus.RETURNED, first.status());
        assertEquals("图示有误", first.returnReason());
        assertEquals(com.seii.legal.common.enums.SubmissionStatus.SUBMITTED, second.status());
        assertTrue(adjudications.deletedDecisionRounds.contains("r1"));
        assertTrue(adjudications.findDecisionsByRound("r1").isEmpty());
        assertTrue(annotations.invalidatedRounds.contains("r1"));
        assertEquals(TaskStatus.REOPENED, tasks.findById("t1").orElseThrow().status());
        assertEquals(1, events.size());
        DomainNotificationEvent event = events.get(0);
        assertEquals("TASK_RETURNED", event.type());
        assertEquals("提交被退回修改", event.subject());
        assertEquals(List.of("a1"), event.receiverIds());
        assertTrue(event.content().contains("任务《任务》的标注轮提交被退回修改"));
        assertTrue(event.content().contains("请修改后重新提交"));
        assertTrue(event.content().contains("原因：图示有误"));
        assertTrue(event.content().contains("定位：/annotate?taskId=t1&documentId=d1"));
    }

    @Test
    void returnRoundRejectsFrozenRoundConfirmedAndWithdrawnTasks() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "{}"),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", "{}"));
        tasks.submittedRounds.add("r1");

        AppResult<Void> frozen = service.returnRoundSubmissions("cred",
                new RoundReturnCommand("t1", "d1", RoundType.STRUCTURED,
                        List.of("a1"), "图示有误"));
        assertFalse(frozen.success());
        assertEquals("本轮裁定已提交，当前轮次已冻结，请退回上游轮次后重新处理", frozen.message());
        assertTrue(annotations.returnedSubmissionIds.isEmpty());
        assertTrue(adjudications.deletedDecisionRounds.isEmpty());
        assertEquals(TaskStatus.STRUCTURED_PENDING, tasks.findById("t1").orElseThrow().status());

        task("t2", "u-arb", TaskStatus.CONFIRMED, "d1");
        AppResult<Void> confirmed = service.returnRoundSubmissions("cred",
                new RoundReturnCommand("t2", "d1", RoundType.STRUCTURED,
                        List.of("a1"), "图示有误"));
        assertFalse(confirmed.success());
        assertEquals("任务已确认，只读状态不能退回提交", confirmed.message());

        task("t3", "u-arb", TaskStatus.WITHDRAWN, "d1");
        AppResult<Void> withdrawn = service.returnRoundSubmissions("cred",
                new RoundReturnCommand("t3", "d1", RoundType.STRUCTURED,
                        List.of("a1"), "图示有误"));
        assertFalse(withdrawn.success());
        assertEquals("任务已撤回，不能退回提交", withdrawn.message());
    }

    @Test
    void returnRoundValidatesParametersAndEligibleSubmissionsBeforeWriting() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "{}"));

        AppResult<Void> missingDoc = service.returnRoundSubmissions("cred",
                new RoundReturnCommand("t1", " ", RoundType.STRUCTURED,
                        List.of("a1"), "原因"));
        assertFalse(missingDoc.success());
        assertEquals("缺少退回参数", missingDoc.message());

        AppResult<Void> noAnnotators = service.returnRoundSubmissions("cred",
                new RoundReturnCommand("t1", "d1", RoundType.STRUCTURED,
                        List.of(), "原因"));
        assertFalse(noAnnotators.success());
        assertEquals("请选择要退回的标注员", noAnnotators.message());

        AppResult<Void> blankReason = service.returnRoundSubmissions("cred",
                new RoundReturnCommand("t1", "d1", RoundType.STRUCTURED,
                        List.of("a1"), "   "));
        assertFalse(blankReason.success());
        assertEquals("退回原因不能为空", blankReason.message());

        // a1 有效、a2 未提交：整体校验失败，a1 也不能被部分退回。
        AppResult<Void> missingSubmission = service.returnRoundSubmissions("cred",
                new RoundReturnCommand("t1", "d1", RoundType.STRUCTURED,
                        List.of("a1", "a2"), "图示有误"));
        assertFalse(missingSubmission.success());
        assertEquals("所选标注员本轮没有可退回的提交", missingSubmission.message());
        assertTrue(annotations.returnedSubmissionIds.isEmpty());
        assertTrue(adjudications.deletedDecisionRounds.isEmpty());
        assertEquals(TaskStatus.STRUCTURED_PENDING, tasks.findById("t1").orElseThrow().status());
    }

    @Test
    void returnRoundAllowsCuttingRoundWithUnifiedCutWhenArbitratingAndClearsArtifacts() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.CUTTING_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.CUTTING);
        activeSubmissions("r1", "d1", RoundType.CUTTING);
        annotations.unifiedCutsByRound.put("r1", new CutVersion("cut-1", "t1", "d1", null,
                RoundType.CUTTING, "r1", List.of("2"), List.of("P1", "P2"), NOW));
        adjudications.decisionsByRound = List.of(decision("c1", "t1", "d1", "r1", "u-arb"));

        AppResult<Void> result = service.returnRoundSubmissions("cred",
                new RoundReturnCommand("t1", "d1", RoundType.CUTTING,
                        List.of("a1"), "切分有误"));

        assertTrue(result.success(), result.message());
        assertEquals(List.of("s-r1-a1"), annotations.returnedSubmissionIds);
        assertTrue(adjudications.deletedDecisionRounds.contains("r1"));
        assertFalse(annotations.findCutVersionByRound("r1", null).isPresent());
        assertEquals(TaskStatus.REOPENED, tasks.findById("t1").orElseThrow().status());
    }

    @Test
    void withdrawnTaskIsRejectedByArbiterOperationsAndExpertReply() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.WITHDRAWN, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);

        AppResult<Void> decide = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));
        assertFalse(decide.success());
        assertEquals("任务已撤回，不能继续裁定", decide.message());

        AppResult<Void> submit = service.submitRound("cred",
                new RoundSubmitCommand("t1", "d1", RoundType.STRUCTURED));
        assertFalse(submit.success());
        assertEquals("任务已撤回，不能继续裁定", submit.message());

        AppResult<ExpertQuestionCreated> ask = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指南3.2", "标签选择",
                        "甲SM/乙SF", "u-exp", "疑难"));
        assertFalse(ask.success());
        assertEquals("任务已撤回，不能继续裁定", ask.message());

        AppResult<Void> review = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg1", true, List.of()));
        assertFalse(review.success());
        assertEquals("任务已撤回，不能继续裁定", review.message());

        AppResult<UnifiedCutView> unified = service.unifiedCut("cred",
                new UnifiedCutCommand("t1", "d1", "a1"));
        assertFalse(unified.success());
        assertEquals("任务已撤回，不能继续裁定", unified.message());

        adjudications.questions.put("q1", new ExpertQuestion("q1", "t1", "d1", "i-0-4",
                "u-exp", "指南条款：3.2", QuestionStatus.PENDING, NOW, null,
                "r1", 0, 4, "甲乙", "任务", "测试文书", "3.2"));
        login("u-exp", IdentityType.EXPERT);
        AppResult<String> reply = service.replyExpert("cred",
                new ExpertReplyCommand("q1", "应为SM", "依据指南", false, false));
        assertFalse(reply.success());
        assertEquals("任务已撤回，不能回复专家问题", reply.message());
        assertNull(adjudications.lastReply);
    }

    @Test
    void decideSubmitAndAskExpertRejectWhenReturnedSubmissionNotResubmitted() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", "{}"),
                new Submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2",
                        NOW, "v1", "{}",
                        com.seii.legal.common.enums.SubmissionStatus.RETURNED, "退回修改"));

        AppResult<Void> decide = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));
        assertFalse(decide.success());
        assertEquals("本轮尚有标注员未提交或提交已被退回，暂不能裁定", decide.message());

        AppResult<Void> submit = service.submitRound("cred",
                new RoundSubmitCommand("t1", "d1", RoundType.STRUCTURED));
        assertFalse(submit.success());
        assertEquals("本轮尚有标注员未提交或提交已被退回，暂不能提交", submit.message());
        assertFalse(tasks.isRoundSubmitted("r1"));

        AppResult<ExpertQuestionCreated> ask = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指南3.2", "标签选择",
                        "甲SM/乙SF", "u-exp", "疑难"));
        assertFalse(ask.success());
        assertEquals("本轮尚有标注员未提交或提交已被退回，暂不能裁定", ask.message());
        assertNull(adjudications.lastQuestion);
    }

    @Test
    void decideRejectsOverlongReasonAndAcceptsBoundaryValue() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);

        AppResult<Void> tooLong = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理".repeat(301), null));
        assertFalse(tooLong.success());
        assertTrue(tooLong.message().contains("裁定理由不能超过 300 个字符"), tooLong.message());
        assertNull(adjudications.lastDecision);

        AppResult<Void> boundary = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "d1", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理".repeat(300), null));
        assertTrue(boundary.success(), boundary.message());
        assertNotNull(adjudications.lastDecision);
    }

    @Test
    void askExpertRejectsOverlongFieldsAndAcceptsBoundaryValues() {
        login("u-arb", IdentityType.ARBITER);
        task("t1", "u-arb", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);

        AppResult<ExpertQuestionCreated> longClause = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指".repeat(501), "标签", "结果",
                        "u-exp", "说明"));
        assertFalse(longClause.success());
        assertTrue(longClause.message().contains("指南条款不能超过 500 个字符"));
        assertNull(adjudications.lastQuestion);

        AppResult<ExpertQuestionCreated> longLabel = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指南3.2", "标".repeat(201), "结果",
                        "u-exp", "说明"));
        assertFalse(longLabel.success());
        assertTrue(longLabel.message().contains("冲突标签不能超过 200 个字符"));

        AppResult<ExpertQuestionCreated> longResults = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指南3.2", "标签", "结".repeat(2001),
                        "u-exp", "说明"));
        assertFalse(longResults.success());
        assertTrue(longResults.message().contains("标注员结果概述不能超过 2000 个字符"));

        AppResult<ExpertQuestionCreated> longNote = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指南3.2", "标签", "结果",
                        "u-exp", "说".repeat(2001)));
        assertFalse(longNote.success());
        assertTrue(longNote.message().contains("专家问题说明不能超过 2000 个字符"));
        assertNull(adjudications.lastQuestion);

        AppResult<ExpertQuestionCreated> boundary = service.askExpert("cred",
                new ExpertQuestionCommand("t1", "d1", "指".repeat(500), "标".repeat(200),
                        "结".repeat(2000), "u-exp", "说".repeat(2000)));
        assertTrue(boundary.success(), boundary.message());
        assertNotNull(adjudications.lastQuestion);
    }

    @Test
    void finalReviewerPermissionsAreSeparatedFromArbiterDecisions() {
        login("u-arb", IdentityType.ARBITER);
        login("u-final", IdentityType.ARBITER);
        taskWithFinalReviewer("t1", "u-arb", "u-final", TaskStatus.STRUCTURED_PENDING, "d1");
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        activeSubmissions("r1", "d1", RoundType.STRUCTURED);
        annotations.diagrams.put("dg1", new Diagram("dg1", "rel1", List.of("P1"),
                List.of("P1->n1"), "{}", 1, null, "u-arb", NOW));
        annotations.diagramRounds.put("dg1", "r1");
        intervalRule.result = new IntervalResult(100.0, 0.0, List.of());

        // 任务仲裁员仍可做裁定，但不能做图示审查/最终就绪/最终确认。
        login("u-arb", IdentityType.ARBITER);
        AppResult<Void> decided = service.decide("cred", new DecideCommand(
                "t1", "d1", RoundType.STRUCTURED, "i-2-3", "标签选择", "P4",
                "SM", "SF", "认可甲", "SM", "理由", null));
        assertTrue(decided.success(), decided.message());
        AppResult<Void> arbiterReview = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg1", true, List.of()));
        assertFalse(arbiterReview.success());
        assertEquals("只有本任务最终审查人可以执行图示审查或最终确认", arbiterReview.message());
        AppResult<FinalReadinessView> arbiterReadiness = service.finalReadiness("cred", "t1");
        assertFalse(arbiterReadiness.success());
        assertEquals("只有本任务最终审查人可以执行图示审查或最终确认", arbiterReadiness.message());
        AppResult<Void> arbiterConfirm = service.finalConfirm("cred",
                new FinalConfirmCommand("t1", "d1"));
        assertFalse(arbiterConfirm.success());
        assertEquals("只有本任务最终审查人可以执行图示审查或最终确认", arbiterConfirm.message());
        AppResult<String> arbiterSaveDiagram = service.saveArbiterDiagram("cred",
                new com.seii.legal.function.dto.adjudication.SaveArbiterDiagramCommand(
                        "t1", "d1", RoundType.STRUCTURED, List.of()));
        assertFalse(arbiterSaveDiagram.success());
        assertEquals("只有本任务最终审查人可以执行图示审查或最终确认", arbiterSaveDiagram.message());

        // 独立最终审查人可以审查图示、查看最终就绪。
        login("u-final", IdentityType.ARBITER);
        AppResult<Void> reviewerReview = service.reviewDiagram("cred",
                new DiagramReviewCommand("t1", "d1", "dg1", true, List.of()));
        assertTrue(reviewerReview.success(), reviewerReview.message());
        assertEquals("u-final", adjudications.lastReview.reviewerId());
        AppResult<FinalReadinessView> reviewerReadiness = service.finalReadiness("cred", "t1");
        assertTrue(reviewerReadiness.success(), reviewerReadiness.message());
    }

    @Test
    void finalReviewerCanEditContentAndConfirmWithoutBeingTaskArbiter() {
        login("u-arb", IdentityType.ARBITER);
        login("u-final", IdentityType.ARBITER);
        workflowTaskWithFinalReviewer("t1", "u-arb", "u-final", TaskStatus.STRUCTURED_PENDING,
                "d1", new TaskWorkflow("DIRECT_STRUCTURED", false, true, false, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", structuredSubmissionJson()),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", structuredSubmissionJson()));
        annotations.unifiedCutsByRound.put("r1", structuredUnifiedCut());
        tasks.submittedRounds.add("r1");
        login("u-final", IdentityType.ARBITER);

        AppResult<Void> result = service.finalConfirmTask("cred",
                new FinalConfirmTaskCommand("t1", List.of(), finalEditContent()));

        assertTrue(result.success(), result.message());
        FinalVersion saved = adjudications.lastFinalVersion;
        assertNotNull(saved);
        assertEquals("u-final", saved.confirmedBy());
        assertEquals(VersionType.FINAL, saved.versionType());
        assertEquals("r1", saved.roundId());
        CutVersion savedCut = annotations.savedCuts.get(annotations.savedCuts.size() - 1);
        assertEquals(List.of("2"), savedCut.cutPoints());
        assertEquals(List.of("P1", "P2"), savedCut.paragraphIds());
        List<com.seii.legal.data.entity.Element> elements =
                annotations.findElementsByVersion(saved.elementVersionId());
        assertEquals(2, elements.size());
        assertEquals("P1", elements.get(0).elementId());
        assertEquals("甲乙", elements.get(0).content());
        assertEquals("SF", elements.get(0).typeCode());
        assertEquals("理由1", elements.get(0).reason());
        assertEquals(0, elements.get(0).startOffset());
        assertEquals(2, elements.get(0).endOffset());
        assertTrue(elements.get(0).proposition());
        assertEquals("单称", elements.get(0).subtype());
        assertEquals("GF", elements.get(1).typeCode());
        assertEquals("理由2", elements.get(1).reason());
        assertEquals("难题", elements.get(1).difficultQuestion());
        assertEquals(2, elements.get(1).startOffset());
        assertEquals(4, elements.get(1).endOffset());
        assertFalse(elements.get(1).proposition());
        List<Relation> relations = annotations.findRelationsByVersion(saved.relationVersionId());
        assertEquals(1, relations.size());
        assertEquals("R1", relations.get(0).relationId());
        assertEquals("S", relations.get(0).type());
        assertEquals(List.of("P1", "P2"), relations.get(0).elementIds());
        assertEquals("S(P1, P2)", relations.get(0).formalExpression());
        Diagram diagram = annotations.findDiagram(saved.diagramId()).orElseThrow();
        assertEquals("u-final", diagram.createdBy());
        assertEquals("ARBITER", diagram.authorRole());
        assertTrue(diagram.authoritative());
        assertEquals("r1", diagram.roundId());
        assertTrue(diagram.layout().contains("dg-edit"));

        assertEquals("t1", adjudications.confirmedTaskId);
        assertEquals("u-final", adjudications.confirmedBy);
        com.seii.legal.data.entity.TaskChangeLog log =
                tasks.changeLogs.get(tasks.changeLogs.size() - 1);
        assertEquals("FINAL_EDIT_CONFIRM", log.action());
        assertEquals("u-final", log.operatorId());
        assertEquals(TaskStatus.STRUCTURED_PENDING, log.beforeStatus());
        assertEquals(TaskStatus.CONFIRMED, log.afterStatus());
        assertTrue(log.reason().contains("切分变更"));
        assertTrue(log.reason().contains("要素变更"));
        assertTrue(log.reason().contains("关系变更"));
        assertTrue(log.reason().contains("图示变更"));

        AppResult<FinalResultView> finalResult = service.finalResult("cred", "t1", "d1");
        assertTrue(finalResult.success(), finalResult.message());
        assertTrue(finalResult.data().finalVersionReady());
        assertEquals(2, finalResult.data().segments().size());
        assertEquals("P1", finalResult.data().segments().get(0).get("id"));
        assertEquals("甲乙", finalResult.data().segments().get(0).get("text"));
        assertEquals("SF", finalResult.data().segments().get(0).get("type"));
        assertEquals("单称", finalResult.data().segments().get(0).get("subtype"));
        assertEquals("理由1", finalResult.data().segments().get(0).get("reason"));
        assertEquals("GF", finalResult.data().segments().get(1).get("type"));
        assertEquals("理由2", finalResult.data().segments().get(1).get("reason"));
        assertEquals("难题", finalResult.data().segments().get(1).get("difficultQuestion"));
        assertEquals(1, finalResult.data().relations().size());
        assertEquals("S(P1, P2)", finalResult.data().relations().get(0).get("formal"));
        assertEquals(1, finalResult.data().diagram().size());
        assertEquals("u-final", finalResult.data().confirmedBy());
    }

    @Test
    void nonFinalReviewerCannotEditConfirmOrRejectContentMismatch() {
        login("u-arb", IdentityType.ARBITER);
        login("u-final", IdentityType.ARBITER);
        workflowTaskWithFinalReviewer("t1", "u-arb", "u-final", TaskStatus.STRUCTURED_PENDING,
                "d1", new TaskWorkflow("DIRECT_STRUCTURED", false, true, false, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", structuredSubmissionJson()),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", structuredSubmissionJson()));
        annotations.unifiedCutsByRound.put("r1", structuredUnifiedCut());
        tasks.submittedRounds.add("r1");

        login("u-arb", IdentityType.ARBITER);
        AppResult<Void> arbiterEdit = service.finalConfirmTask("cred",
                new FinalConfirmTaskCommand("t1", List.of(), finalEditContent()));
        assertFalse(arbiterEdit.success());
        assertEquals("只有本任务最终审查人可以执行图示审查或最终确认", arbiterEdit.message());
        assertNull(adjudications.lastFinalVersion);
        assertTrue(tasks.changeLogs.isEmpty());

        login("u-final", IdentityType.ARBITER);
        Map<String, Object> mismatch = finalEditContent();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> segments = (List<Map<String, Object>>) mismatch.get("segments");
        segments.get(0).put("text", "甲乙丙");
        AppResult<Void> rejected = service.finalConfirmTask("cred",
                new FinalConfirmTaskCommand("t1", List.of(), mismatch));
        assertFalse(rejected.success());
        assertTrue(rejected.message().contains("分段文本与文书原文不一致"));
        assertNull(adjudications.lastFinalVersion);
        assertTrue(tasks.changeLogs.isEmpty());
    }

    @Test
    void finalReviewerReturnToStructuredYieldsArbitrationAndResubmitNeedsReviewAgain() {
        login("u-arb", IdentityType.ARBITER);
        login("u-final", IdentityType.ARBITER);
        workflowTaskWithFinalReviewer("t1", "u-arb", "u-final", TaskStatus.STRUCTURED_PENDING,
                "d1", new TaskWorkflow("DIRECT_STRUCTURED", false, true, true, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", structuredSubmissionJson()),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", structuredSubmissionJson()));
        annotations.unifiedCutsByRound.put("r1", structuredUnifiedCut());
        tasks.submittedRounds.add("r1");
        adjudications.reviewsByDocument.put("t1:d1", List.of(
                new DiagramReview("rv1", "t1", "d1", "dg1", "u-final", NOW, "通过", List.of(), "r1")));
        adjudications.finalVersions.put("t1:d1", finalVersion("d1", "r1", "c1"));

        login("u-final", IdentityType.ARBITER);
        AppResult<Void> returned = service.returnToRound("cred",
                new ReturnToRoundCommand("t1", "d1", "STRUCTURED", "需要补充裁定"));
        assertTrue(returned.success(), returned.message());
        assertFalse(tasks.isRoundSubmitted("r1"));
        assertTrue(annotations.invalidatedRounds.contains("r1"));
        assertTrue(adjudications.findDiagramReviews("t1", "d1").isEmpty());
        assertTrue(adjudications.findFinalVersion("t1", "d1", VersionType.FINAL).isEmpty());
        assertEquals(TaskPhase.STRUCTURED_ARBITRATING,
                stateResolver.resolve(tasks.findById("t1").orElseThrow()).phase());
        com.seii.legal.data.entity.TaskChangeLog log =
                tasks.changeLogs.get(tasks.changeLogs.size() - 1);
        assertEquals("RETURN_TO_STRUCTURED", log.action());
        assertEquals(TaskStatus.STRUCTURED_PENDING, log.afterStatus());
        assertTrue(log.reason().contains("STRUCTURED"));
        assertTrue(log.reason().contains("需要补充裁定"));

        login("u-arb", IdentityType.ARBITER);
        AppResult<Void> resubmitted = service.submitRound("cred",
                new RoundSubmitCommand("t1", "d1", RoundType.STRUCTURED));
        assertTrue(resubmitted.success(), resubmitted.message());
        assertTrue(tasks.isRoundSubmitted("r1"));
        assertEquals(TaskPhase.DIAGRAM_REVIEW_PENDING,
                stateResolver.resolve(tasks.findById("t1").orElseThrow()).phase());
    }

    @Test
    void finalReviewerReturnToCuttingYieldsCuttingArbitratingAndResubmitOpensNewStructuredRound() {
        login("u-arb", IdentityType.ARBITER);
        login("u-final", IdentityType.ARBITER);
        workflowTaskWithFinalReviewer("t1", "u-arb", "u-final", TaskStatus.STRUCTURED_PENDING,
                "d1", new TaskWorkflow("LIGHT", true, true, false, false));
        tasks.rounds.put("r-cut", new TaskRound("r-cut", "t1", "d1", RoundType.CUTTING, 1,
                "CLOSED", NOW.minusHours(2), NOW.minusHours(1)));
        tasks.rounds.put("r-s1", new TaskRound("r-s1", "t1", "d1", RoundType.STRUCTURED, 1,
                "OPEN", NOW.minusHours(1), null));
        tasks.submittedRounds.add("r-s1");
        annotations.submissions = List.of(
                submission("s-s1", "t1", "d1", RoundType.STRUCTURED, "r-s1", "a1", structuredSubmissionJson()),
                submission("s-s2", "t1", "d1", RoundType.STRUCTURED, "r-s1", "a2", structuredSubmissionJson()),
                submission("c1", "t1", "d1", RoundType.CUTTING, "r-cut", "a1", cuttingSubmissionJson()),
                submission("c2", "t1", "d1", RoundType.CUTTING, "r-cut", "a2", cuttingSubmissionJson()));
        annotations.unifiedCutsByRound.put("r-cut", new CutVersion("cut-old", "t1", "d1", null,
                RoundType.CUTTING, "r-cut", List.of("2"), List.of("P1", "P2"), NOW));
        adjudications.reviewsByDocument.put("t1:d1", List.of(
                new DiagramReview("rv1", "t1", "d1", "dg1", "u-final", NOW, "通过", List.of(), "r-s1")));
        adjudications.finalVersions.put("t1:d1", finalVersion("d1", "r-s1", null));

        login("u-final", IdentityType.ARBITER);
        AppResult<Void> returned = service.returnToRound("cred",
                new ReturnToRoundCommand("t1", "d1", "CUTTING", "切分需重做"));
        assertTrue(returned.success(), returned.message());
        assertEquals(TaskStatus.CUTTING_PENDING, tasks.findById("t1").orElseThrow().status());
        assertEquals(TaskPhase.CUTTING_ARBITRATING,
                stateResolver.resolve(tasks.findById("t1").orElseThrow()).phase());
        TaskRound reopenedCut = tasks.findRound("r-cut").orElseThrow();
        assertNull(reopenedCut.closedAt());
        assertNotNull(tasks.findRound("r-s1").orElseThrow().closedAt());
        assertTrue(annotations.invalidatedRounds.contains("r-cut"));
        assertTrue(annotations.invalidatedRounds.contains("r-s1"));
        assertFalse(annotations.findCutVersionByRound("r-cut", null).isPresent());
        assertTrue(adjudications.findDiagramReviews("t1", "d1").isEmpty());
        assertTrue(adjudications.findFinalVersion("t1", "d1", VersionType.FINAL).isEmpty());
        com.seii.legal.data.entity.TaskChangeLog log =
                tasks.changeLogs.get(tasks.changeLogs.size() - 1);
        assertEquals("RETURN_TO_CUTTING", log.action());
        assertEquals(TaskStatus.CUTTING_PENDING, log.afterStatus());
        assertTrue(log.reason().contains("CUTTING"));
        assertTrue(log.reason().contains("切分需重做"));

        login("u-arb", IdentityType.ARBITER);
        AppResult<Void> resubmitted = service.submitRound("cred",
                new RoundSubmitCommand("t1", "d1", RoundType.CUTTING));
        assertTrue(resubmitted.success(), resubmitted.message());
        assertEquals(TaskStatus.CUTTING_CONFIRMED, tasks.findById("t1").orElseThrow().status());
        TaskRound newStructured = tasks.findCurrentRound("t1", "d1", RoundType.STRUCTURED)
                .orElseThrow();
        assertEquals(2, newStructured.sequence());
        assertFalse("r-s1".equals(newStructured.roundId()));
        assertNotNull(tasks.findRound("r-s1").orElseThrow().closedAt());
        assertTrue(annotations.findCutVersionByRound(newStructured.roundId(), null).isPresent());
        assertEquals(TaskPhase.STRUCTURED_ANNOTATING,
                stateResolver.resolve(tasks.findById("t1").orElseThrow()).phase());
    }

    @Test
    void returnToRoundValidatesReviewerReasonAndAllowsStructuredArbiterUpstreamReturn() {
        login("u-arb", IdentityType.ARBITER);
        login("u-final", IdentityType.ARBITER);
        workflowTaskWithFinalReviewer("t1", "u-arb", "u-final", TaskStatus.STRUCTURED_PENDING,
                "d1", new TaskWorkflow("DIRECT_STRUCTURED", false, true, true, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", structuredSubmissionJson()),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", structuredSubmissionJson()));
        annotations.unifiedCutsByRound.put("r1", structuredUnifiedCut());
        tasks.submittedRounds.add("r1");
        adjudications.reviewsByDocument.put("t1:d1", List.of(
                new DiagramReview("rv1", "t1", "d1", "dg1", "u-final", NOW, "通过", List.of(), "r1")));

        // 非最终审查人的任务仲裁员不能在最终确认阶段退回。
        login("u-arb", IdentityType.ARBITER);
        AppResult<Void> arbiterReturn = service.returnToRound("cred",
                new ReturnToRoundCommand("t1", "d1", "STRUCTURED", "退回"));
        assertFalse(arbiterReturn.success());
        assertTrue(arbiterReturn.message().contains("最终审查人"));

        login("u-final", IdentityType.ARBITER);
        AppResult<Void> blankReason = service.returnToRound("cred",
                new ReturnToRoundCommand("t1", "d1", "STRUCTURED", "   "));
        assertFalse(blankReason.success());
        assertEquals("请填写退回原因", blankReason.message());

        // 结构化待裁定阶段（未冻结）任务仲裁员可以继续退回切分轮。
        tasks.submittedRounds.remove("r1");
        tasks.rounds.put("r-cut", new TaskRound("r-cut", "t1", "d1", RoundType.CUTTING, 1,
                "CLOSED", NOW.minusHours(2), NOW.minusHours(1)));
        login("u-arb", IdentityType.ARBITER);
        AppResult<Void> wrongTarget = service.returnToRound("cred",
                new ReturnToRoundCommand("t1", "d1", "STRUCTURED", "退回结构化"));
        assertFalse(wrongTarget.success());
        assertEquals("当前阶段只能退回到切分轮", wrongTarget.message());
        AppResult<Void> cutReturn = service.returnToRound("cred",
                new ReturnToRoundCommand("t1", "d1", "CUTTING", "继续退回切分"));
        assertTrue(cutReturn.success(), cutReturn.message());
        assertEquals(TaskStatus.CUTTING_PENDING, tasks.findById("t1").orElseThrow().status());
        assertEquals("RETURN_TO_CUTTING", tasks.changeLogs.get(tasks.changeLogs.size() - 1).action());
    }

    @Test
    void finalConfirmRejectsWhenStructuredRoundNotSubmitted() {
        login("u-final", IdentityType.ARBITER);
        workflowTaskWithFinalReviewer("t1", "u-arb", "u-final", TaskStatus.STRUCTURED_PENDING,
                "d1", new TaskWorkflow("DIRECT_STRUCTURED", false, true, false, false));
        round("r1", "t1", "d1", RoundType.STRUCTURED);
        annotations.submissions = List.of(
                submission("s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", structuredSubmissionJson()),
                submission("s2", "t1", "d1", RoundType.STRUCTURED, "r1", "a2", structuredSubmissionJson()));
        annotations.unifiedCutsByRound.put("r1", structuredUnifiedCut());

        AppResult<Void> result = service.finalConfirmTask("cred",
                new FinalConfirmTaskCommand("t1", List.of(), finalEditContent()));

        assertFalse(result.success());
        assertTrue(result.message().contains("本轮标注裁定尚未提交"), result.message());
        assertNull(adjudications.lastFinalVersion);
    }

    private static CutVersion structuredUnifiedCut() {
        return new CutVersion("c1", "t1", "d1", null, RoundType.STRUCTURED, "r1",
                List.of("2"), List.of("P1", "P2"), NOW);
    }

    private static String structuredSubmissionJson() {
        return "{\"segments\":[{\"id\":\"P1\",\"start\":0,\"end\":2,\"type\":\"SF\"},"
                + "{\"id\":\"P2\",\"start\":2,\"end\":4,\"type\":\"GF\"}],"
                + "\"pieces\":[],\"relations\":[],\"diagram\":[]}";
    }

    private static String cuttingSubmissionJson() {
        return "{\"segments\":[{\"id\":\"P1\",\"start\":0,\"end\":2,\"text\":\"甲乙\",\"type\":\"\"},"
                + "{\"id\":\"P2\",\"start\":2,\"end\":4,\"text\":\"丙丁\",\"type\":\"\"}],"
                + "\"pieces\":[],\"relations\":[],\"diagram\":[]}";
    }

    private static Map<String, Object> finalEditContent() {
        Map<String, Object> p1 = new java.util.LinkedHashMap<>();
        p1.put("id", "P1");
        p1.put("text", "甲乙");
        p1.put("type", "SF");
        p1.put("subtype", "单称");
        p1.put("proposition", true);
        p1.put("reason", "理由1");
        p1.put("difficultQuestion", "");
        Map<String, Object> p2 = new java.util.LinkedHashMap<>();
        p2.put("id", "P2");
        p2.put("text", "丙丁");
        p2.put("type", "GF");
        p2.put("subtype", "");
        p2.put("proposition", false);
        p2.put("reason", "理由2");
        p2.put("difficultQuestion", "难题");
        Map<String, Object> relation = new java.util.LinkedHashMap<>();
        relation.put("id", "R1");
        relation.put("type", "S");
        relation.put("members", List.of("P1", "P2"));
        Map<String, Object> node = new java.util.LinkedHashMap<>();
        node.put("id", "n1");
        Map<String, Object> relNode = new java.util.LinkedHashMap<>();
        relNode.put("id", "r1");
        Map<String, Object> edge = new java.util.LinkedHashMap<>();
        edge.put("from", "n1");
        edge.put("to", "r1");
        Map<String, Object> diagram = new java.util.LinkedHashMap<>();
        diagram.put("id", "dg-edit");
        diagram.put("title", "编辑图示");
        diagram.put("nodes", List.of(node));
        diagram.put("relNodes", List.of(relNode));
        diagram.put("edges", List.of(edge));
        Map<String, Object> content = new java.util.LinkedHashMap<>();
        content.put("segments", List.of(p1, p2));
        content.put("relations", List.of(relation));
        content.put("diagram", List.of(diagram));
        return content;
    }

    private void login(String accountId, IdentityType identity) {
        LoginUser user = new LoginUser(accountId, SystemType.ANNOTATION, identity,
                "cred", NOW.plusHours(1));
        sessions.users.put("cred", user);
        accounts.accounts.put(accountId, new Account(accountId, accountId, "pw", accountId, "课程组",
                AccountStatus.ENABLED, List.of(new Role(identity.name(), identity.name(), SystemType.ANNOTATION))));
        identities.roles = Set.of(identity);
    }

    private void annotator(String accountId, String name) {
        accounts.accounts.put(accountId, new Account(accountId, accountId, "pw", name, "课程组",
                AccountStatus.ENABLED,
                List.of(new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION))));
    }

    /** 为当前轮补齐任务全部标注员（a1/a2）的有效提交，满足裁定/提交/专家问题前置校验。 */
    private void activeSubmissions(String roundId, String documentId, RoundType roundType) {
        annotations.submissions = List.of(
                submission("s-" + roundId + "-a1", "t1", documentId, roundType, roundId, "a1", "{}"),
                submission("s-" + roundId + "-a2", "t1", documentId, roundType, roundId, "a2", "{}"));
    }

    private static String annotationJson(String firstType, String secondType) {
        return "{\"segments\":["
                + "{\"id\":\"P1\",\"start\":0,\"end\":2,\"type\":\"" + firstType + "\"},"
                + "{\"id\":\"P2\",\"start\":2,\"end\":3,\"type\":\"" + firstType + "\"}],"
                + "\"pieces\":["
                + "{\"id\":\"P1\",\"type\":\"" + firstType + "\",\"text\":\"甲乙\"},"
                + "{\"id\":\"P2\",\"type\":\"" + secondType + "\",\"text\":\"丙\"}]}";
    }

    private static String relationAnnotationJson(
            String secondPieceId, int secondEnd, String secondText, String formal) {
        return "{\"segments\":["
                + "{\"id\":\"P1\",\"start\":0,\"end\":2,\"type\":\"SF\"},"
                + "{\"id\":\"" + secondPieceId + "\",\"start\":2,\"end\":" + secondEnd + ",\"type\":\"GF\"}],"
                + "\"pieces\":["
                + "{\"id\":\"P1\",\"type\":\"SF\",\"text\":\"甲乙\"},"
                + "{\"id\":\"" + secondPieceId + "\",\"type\":\"GF\",\"text\":\"" + secondText + "\"}],"
                + "\"relations\":[{\"id\":\"R1\",\"type\":\"S\",\"members\":[\"P1\",\""
                + secondPieceId + "\"],\"formal\":\"" + formal + "\"}]}";
    }

    private void task(String taskId, String arbiterId, TaskStatus status, String documentId) {
        tasks.tasks.put(taskId, new AnnotationTask(taskId, SystemType.ANNOTATION, "任务", "说明",
                NOW.plusDays(1), "v1", List.of(documentId), List.of("a1", "a2"), arbiterId,
                status, true, "u-mgr", NOW.minusDays(1), null));
    }

    private void taskWithFinalReviewer(String taskId, String arbiterId, String finalReviewerId,
                                       TaskStatus status, String documentId) {
        tasks.tasks.put(taskId, new AnnotationTask(taskId, SystemType.ANNOTATION, "任务", "说明",
                NOW.plusDays(1), "v1", documentId, List.of("a1", "a2"), arbiterId,
                status, true, "u-mgr", NOW.minusDays(1), null, TaskWorkflow.full(), finalReviewerId));
    }

    private void workflowTask(String taskId, String arbiterId, TaskStatus status,
                              List<String> documentIds, TaskWorkflow workflow) {
        tasks.tasks.put(taskId, new AnnotationTask(taskId, SystemType.ANNOTATION, "任务", "说明",
                NOW.plusDays(1), "v1", documentIds, List.of("a1", "a2"), arbiterId,
                status, true, "u-mgr", NOW.minusDays(1), null, workflow));
    }

    private void workflowTaskWithFinalReviewer(String taskId, String arbiterId, String finalReviewerId,
                                               TaskStatus status, String documentId, TaskWorkflow workflow) {
        tasks.tasks.put(taskId, new AnnotationTask(taskId, SystemType.ANNOTATION, "任务", "说明",
                NOW.plusDays(1), "v1", documentId, List.of("a1", "a2"), arbiterId,
                status, true, "u-mgr", NOW.minusDays(1), null, workflow, finalReviewerId));
    }

    private static DiffItem diff(String object) {
        return new DiffItem("标签选择", object, "SM", "SF", "判定");
    }

    private static CutVersion unifiedCut(String versionId, String documentId, String roundId) {
        return new CutVersion(versionId, "t1", documentId, null, RoundType.STRUCTURED, roundId,
                List.of("0:2"), List.of("P1"), NOW);
    }

    private static FinalVersion finalVersion(String documentId, String roundId, String cutVersionId) {
        return new FinalVersion("fv-" + documentId, "t1", documentId, roundId, VersionType.FINAL,
                cutVersionId, null, null, null, "v1", "u-arb", NOW, "CONFIRMED");
    }


    private void round(String roundId, String taskId, String documentId, RoundType type) {
        tasks.rounds.put(roundId,
                new TaskRound(roundId, taskId, documentId, type, 1, "OPEN", NOW, null));
    }

    private static Submission submission(String id, String taskId, String documentId, RoundType round,
                                         String roundId, String annotatorId, String content) {
        return new Submission(id, taskId, documentId, round, roundId, annotatorId, NOW, "v1", content,
                com.seii.legal.common.enums.SubmissionStatus.SUBMITTED, null);
    }

    private static AdjudicationRecord decision(String conflictId, String taskId, String documentId,
                                               String roundId, String arbiterId) {
        return new AdjudicationRecord("dec-" + conflictId, taskId, documentId, RoundType.STRUCTURED,
                roundId, conflictId, "标签选择", "P4", "SM", "SF", "认可甲", "SM", arbiterId, NOW,
                null, null, null, "理由", null);
    }

    private static ExpertQuestion question(String id, String expertId) {
        return new ExpertQuestion(id, "t1", "d1", "d1", expertId, "问题", QuestionStatus.PENDING, NOW, null);
    }

    private static final class FakeDocumentRepository implements DocumentRepository {
        private final Map<String, Document> documentsById = new HashMap<>();

        private FakeDocumentRepository() {
            documentsById.put("d1", new Document("d1", "测试文书", "（2026）测1号", "判决书",
                    "甲乙丙丁", null, "u1", NOW, "PRIVATE", SystemType.ANNOTATION, "甲乙丙丁", "0:4"));
        }

        @Override
        public Optional<Document> findById(String documentId) {
            return Optional.ofNullable(documentsById.get(documentId));
        }

        @Override
        public String save(Document value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Document> findByCaseNo(String caseNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<Document> search(String keyword, SystemType system, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveCaseInfo(String documentId, CaseInfo caseInfo, boolean autoParsed,
                                 boolean manualEdited, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CaseInfo> findCaseInfo(String documentId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveRangeChange(String documentId, String beforeRange, String afterRange,
                                    String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeSessionRepository implements SessionRepository {
        private final Map<String, LoginUser> users = new HashMap<>();

        @Override
        public String save(LoginUser user) {
            users.put(user.credential(), user);
            return user.credential();
        }

        @Override
        public Optional<LoginUser> findByCredential(String credential) {
            return Optional.ofNullable(users.get(credential));
        }

        @Override
        public void delete(String credential) {
            users.remove(credential);
        }
    }

    private static final class FakeAccountRepository implements AccountRepository {
        private final Map<String, Account> accounts = new HashMap<>();

        @Override
        public Optional<Account> findById(String accountId) {
            return Optional.ofNullable(accounts.get(accountId));
        }

        @Override
        public Optional<Account> findByAccount(String account) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<Account> search(String keyword, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<Account> search(String keyword, IdentityType identity, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String save(Account account) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateStatus(String accountId, AccountStatus status, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Role> findRoles(String accountId) {
            return accounts.get(accountId).roles();
        }

        @Override
        public void saveRoles(String accountId, List<Role> roles, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveChangeLog(com.seii.legal.data.entity.AccountChangeLog log) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeIdentityRule implements IdentityRule {
        private Set<IdentityType> roles = Set.of();

        @Override
        public boolean hasRole(Account account, IdentityType identity) {
            return roles.contains(identity);
        }

        @Override
        public DataScope resolveScope(LoginUser user, String taskId, String classId) {
            return DataScope.TASK_SUBMISSIONS;
        }

        @Override
        public boolean isEnabled(Account account) {
            return account.status() == AccountStatus.ENABLED;
        }

        @Override
        public List<IdentityOption> availableIdentities(Account account) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeTaskRepository implements TaskRepository {
        private final Map<String, AnnotationTask> tasks = new HashMap<>();
        private final Map<String, TaskRound> rounds = new java.util.LinkedHashMap<>();
        private final Set<String> submittedRounds = new java.util.HashSet<>();
        private final List<com.seii.legal.data.entity.TaskChangeLog> changeLogs = new ArrayList<>();
        private int roundSequence;

        @Override
        public boolean isRoundSubmitted(String roundId) {
            return submittedRounds.contains(roundId);
        }

        @Override
        public void markRoundSubmitted(String roundId, String taskId, String documentId,
                                       String roundType, String submittedBy, LocalDateTime time) {
            submittedRounds.add(roundId);
        }

        @Override
        public void withdrawRoundSubmission(String roundId, LocalDateTime time) {
            submittedRounds.remove(roundId);
        }

        @Override
        public Optional<AnnotationTask> findById(String taskId) {
            return Optional.ofNullable(tasks.get(taskId));
        }

        @Override
        public Optional<TaskRound> findCurrentRound(String taskId, String documentId, RoundType type) {
            return rounds.values().stream()
                    .filter(round -> round.taskId().equals(taskId)
                            && round.documentId().equals(documentId)
                            && round.type() == type
                            && round.closedAt() == null)
                    .findFirst();
        }

        @Override
        public String save(AnnotationTask task) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update(String taskId, AnnotationTask changes, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateStatus(String taskId, TaskStatus status, String operatorId, LocalDateTime time) {
            AnnotationTask task = tasks.get(taskId);
            if (task != null) {
                tasks.put(taskId, new AnnotationTask(task.taskId(), task.system(), task.name(),
                        task.description(), task.deadline(), task.guideVersion(), task.documentId(),
                        task.annotatorIds(), task.arbiterId(), status, task.draftAllowed(),
                        task.publisherId(), task.publishedAt(), task.withdrawReason(), task.workflow(),
                        task.finalReviewerId()));
            }
        }

        @Override
        public void saveAssignment(String taskId, List<String> annotatorIds, String arbiterId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<com.seii.legal.data.entity.TaskAssignment> findAssignment(String taskId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveRound(TaskRound round) {
            String id = round.roundId() == null ? "round-" + (++roundSequence) : round.roundId();
            rounds.put(id, new TaskRound(id, round.taskId(), round.documentId(), round.type(),
                    round.sequence(), round.status(), round.openedAt(), round.closedAt()));
            return id;
        }

        @Override
        public Optional<TaskRound> findRound(String roundId) {
            return Optional.ofNullable(rounds.get(roundId));
        }

        @Override
        public List<TaskRound> findRounds(String taskId, String documentId) {
            return rounds.values().stream()
                    .filter(round -> round.taskId().equals(taskId)
                            && round.documentId().equals(documentId))
                    .sorted(java.util.Comparator.comparingInt(TaskRound::sequence))
                    .toList();
        }

        @Override
        public void closeRound(String roundId, LocalDateTime time) {
            rounds.replaceAll((key, round) -> round.roundId().equals(roundId)
                    ? new TaskRound(round.roundId(), round.taskId(), round.documentId(),
                            round.type(), round.sequence(), "CLOSED", round.openedAt(), time)
                    : round);
        }

        @Override
        public void reopenRound(String roundId) {
            rounds.replaceAll((key, round) -> round.roundId().equals(roundId)
                    ? new TaskRound(round.roundId(), round.taskId(), round.documentId(),
                            round.type(), round.sequence(), "OPEN", round.openedAt(), null)
                    : round);
        }

        @Override
        public PageResult<AnnotationTask> findByManager(String managerId, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<AnnotationTask> findByArbiter(String arbiterId, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<AnnotationTask> findByAnnotator(String annotatorId, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<AnnotationTask> findAll(SystemType system, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public com.seii.legal.data.entity.TaskProgress findProgress(String taskId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveChangeLog(com.seii.legal.data.entity.TaskChangeLog log) {
            changeLogs.add(log);
        }
    }

    private static final class FakeAnnotationRepository implements AnnotationRepository {
        private List<Submission> submissions = List.of();
        private String lastReturnedSubmissionId;
        private com.seii.legal.common.enums.SubmissionStatus lastSubmissionStatus;
        private final List<String> returnedSubmissionIds = new ArrayList<>();
        private final Map<String, String> returnReasons = new HashMap<>();
        private final List<String> invalidatedRounds = new ArrayList<>();
        private Optional<CutVersion> unifiedCut = Optional.empty();
        private final Map<String, CutVersion> unifiedCutsByRound = new HashMap<>();
        private final Map<String, CutVersion> cuts = new HashMap<>();
        private final List<CutVersion> savedCuts = new ArrayList<>();
        private Optional<String> latestElementVersion = Optional.empty();
        private Optional<String> latestRelationVersion = Optional.empty();
        private Optional<Diagram> diagramByRelationVersion = Optional.empty();
        private final Map<String, Diagram> diagrams = new HashMap<>();
        private final Map<String, String> diagramRounds = new HashMap<>();
        private final Map<String, List<com.seii.legal.data.entity.Element>> elementsByVersion = new HashMap<>();
        private final Map<String, List<Relation>> relationsByVersion = new HashMap<>();
        private final Map<String, String> elementVersionByCut = new HashMap<>();
        private final Map<String, String> relationVersionByElement = new HashMap<>();
        private int elementVersionSequence;
        private int relationVersionSequence;
        private int diagramSequence;
        private String lastSubmissionRoundId;

        @Override
        public List<Submission> findSubmissionsByRound(String roundId, String annotatorId) {
            lastSubmissionRoundId = roundId;
            if (submissions == null) {
                return List.of();
            }
            return submissions.stream()
                    .filter(item -> item != null)
                    .filter(item -> roundId == null || roundId.equals(item.roundId()))
                    .filter(item -> annotatorId == null || annotatorId.equals(item.annotatorId()))
                    .toList();
        }

        @Override
        public Optional<Submission> findSubmissionByRequest(String annotatorId, String requestId) {
            return Optional.empty();
        }

        @Override
        public List<Submission> findSubmissions(String taskId, String documentId, RoundType round, String annotatorId) {
            throw new AssertionError("must use findSubmissionsByRound");
        }

        @Override
        public Optional<CutVersion> findCutVersionByRound(String roundId, String annotatorId) {
            if (annotatorId == null) {
                CutVersion saved = unifiedCutsByRound.get(roundId);
                return saved == null ? unifiedCut : Optional.of(saved);
            }
            return Optional.ofNullable(cuts.get(roundId + "|" + annotatorId));
        }

        @Override
        public Optional<Diagram> findDiagram(String diagramId) {
            return Optional.ofNullable(diagrams.get(diagramId));
        }

        @Override
        public List<Relation> findRelationsByVersion(String relationVersionId) {
            return relationsByVersion.getOrDefault(relationVersionId, List.of());
        }

        @Override
        public String saveCutVersion(CutVersion version) {
            savedCuts.add(version);
            if (version.annotatorId() == null) {
                unifiedCutsByRound.put(version.roundId(), version);
            } else {
                cuts.put(version.roundId() + "|" + version.annotatorId(), version);
            }
            return "cut-" + savedCuts.size();
        }

        @Override
        public Optional<CutVersion> findCutVersion(String versionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CutVersion> findCutVersion(String taskId, String documentId, String annotatorId, RoundType round) {
            return cuts.values().stream()
                    .filter(cut -> taskId.equals(cut.taskId())
                            && documentId.equals(cut.documentId())
                            && cut.round() == round
                            && (annotatorId == null
                            ? cut.annotatorId() == null
                            : annotatorId.equals(cut.annotatorId())))
                    .findFirst();
        }

        @Override
        public String saveElements(String cutVersionId, List<com.seii.legal.data.entity.Element> elements) {
            String versionId = "ev-" + (++elementVersionSequence);
            List<com.seii.legal.data.entity.Element> snapshot = elements == null ? List.of()
                    : elements.stream()
                    .map(element -> new com.seii.legal.data.entity.Element(
                            element.elementId(), cutVersionId, versionId, element.paragraph(),
                            element.typeCode(), element.subtype(), element.sequence(),
                            element.startOffset(), element.endOffset(), element.proposition(),
                            element.difficultQuestion(), element.content(), element.reason()))
                    .toList();
            elementsByVersion.put(versionId, snapshot);
            elementVersionByCut.put(cutVersionId, versionId);
            return versionId;
        }

        @Override
        public List<com.seii.legal.data.entity.Element> findElements(String cutVersionId) {
            String versionId = elementVersionByCut.get(cutVersionId);
            return versionId == null ? List.of() : elementsByVersion.getOrDefault(versionId, List.of());
        }

        @Override
        public List<com.seii.legal.data.entity.Element> findElementsByVersion(String elementVersionId) {
            return elementsByVersion.getOrDefault(elementVersionId, List.of());
        }

        @Override
        public Optional<String> findLatestElementVersion(String cutVersionId) {
            if (elementVersionByCut.containsKey(cutVersionId)) {
                return Optional.of(elementVersionByCut.get(cutVersionId));
            }
            return latestElementVersion;
        }

        @Override
        public String saveRelations(String elementVersionId, List<Relation> relations) {
            String versionId = "rv-" + (++relationVersionSequence);
            List<Relation> snapshot = relations == null ? List.of()
                    : relations.stream()
                    .map(relation -> new Relation(relation.relationId(), elementVersionId,
                            relation.relationNo(), relation.type(), relation.elementIds(),
                            relation.direction(), relation.formalExpression(), relation.nestingLevel()))
                    .toList();
            relationsByVersion.put(versionId, snapshot);
            relationVersionByElement.put(elementVersionId, versionId);
            return versionId;
        }

        @Override
        public List<Relation> findRelations(String elementVersionId) {
            String versionId = relationVersionByElement.get(elementVersionId);
            return versionId == null ? List.of() : relationsByVersion.getOrDefault(versionId, List.of());
        }

        @Override
        public Optional<String> findLatestRelationVersion(String elementVersionId) {
            if (relationVersionByElement.containsKey(elementVersionId)) {
                return Optional.of(relationVersionByElement.get(elementVersionId));
            }
            return latestRelationVersion;
        }

        @Override
        public String saveDiagram(Diagram diagram) {
            String id = diagram.diagramId() == null || diagram.diagramId().isBlank()
                    ? "dg-" + (++diagramSequence) : diagram.diagramId();
            Diagram saved = new Diagram(id, diagram.relationVersionId(), diagram.nodes(),
                    diagram.edges(), diagram.layout(), diagram.version(), diagram.reviewStatus(),
                    diagram.createdBy(), diagram.createdAt(), diagram.roundId(),
                    diagram.authorRole(), diagram.authoritative());
            diagrams.put(id, saved);
            if (diagram.roundId() != null) {
                diagramRounds.put(id, diagram.roundId());
            }
            return id;
        }

        @Override
        public Optional<Diagram> findDiagramByRelationVersion(String relationVersionId) {
            if (diagramByRelationVersion.isPresent()) {
                return diagramByRelationVersion;
            }
            return diagrams.values().stream()
                    .filter(diagram -> relationVersionId.equals(diagram.relationVersionId()))
                    .findFirst();
        }

        @Override
        public Optional<Diagram> findDiagramByRound(String roundId, String annotatorId) {
            if (diagramByRelationVersion.isPresent()) {
                return diagramByRelationVersion;
            }
            return diagrams.values().stream()
                    .filter(diagram -> roundId != null && roundId.equals(diagram.roundId()))
                    .findFirst()
                    .or(() -> diagrams.values().stream().findFirst());
        }

        @Override
        public Optional<Diagram> findDiagramInRound(String diagramId, String roundId) {
            Diagram diagram = diagrams.get(diagramId);
            if (diagram == null) {
                return Optional.empty();
            }
            return roundId.equals(diagramRounds.get(diagramId))
                    ? Optional.of(diagram) : Optional.empty();
        }

        @Override
        public Optional<Diagram> findAuthoritativeDiagram(String roundId) {
            return diagrams.values().stream()
                    .filter(diagram -> roundId != null && roundId.equals(diagram.roundId())
                            && diagram.authoritative())
                    .findFirst();
        }

        @Override
        public void invalidateAuthoritativeDiagrams(String roundId) {
            invalidatedRounds.add(roundId);
            diagrams.replaceAll((id, diagram) -> roundId != null && roundId.equals(diagram.roundId())
                    && diagram.authoritative()
                    ? new Diagram(diagram.diagramId(), diagram.relationVersionId(), diagram.nodes(),
                            diagram.edges(), diagram.layout(), diagram.version(),
                            diagram.reviewStatus(), diagram.createdBy(), diagram.createdAt(),
                            diagram.roundId(), diagram.authorRole(), false)
                    : diagram);
        }

        @Override
        public void deleteUnifiedCutVersion(String roundId, String annotatorId) {
            if (annotatorId == null || annotatorId.isBlank()) {
                unifiedCutsByRound.remove(roundId);
                if (unifiedCut.isPresent() && roundId.equals(unifiedCut.get().roundId())) {
                    unifiedCut = Optional.empty();
                }
            } else {
                cuts.remove(roundId + "|" + annotatorId);
            }
        }

        @Override
        public Optional<String> findElementVersionByRelationVersion(String relationVersionId) {
            return latestElementVersion;
        }

        @Override
        public void saveDraft(com.seii.legal.data.entity.Draft draft) {
            // 结构化轮种子草稿在裁定测试中不影响断言，按 no-op 处理。
        }

        @Override
        public Optional<com.seii.legal.data.entity.Draft> findDraft(String taskId, String documentId, String annotatorId) {
            return Optional.empty();
        }

        @Override
        public Optional<com.seii.legal.data.entity.Draft> findDraftByRound(String roundId, String annotatorId) {
            return Optional.empty();
        }

        @Override
        public void deleteDraftByRound(String roundId, String annotatorId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveSubmission(Submission submission, String requestId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateSubmissionStatus(String submissionId, com.seii.legal.common.enums.SubmissionStatus status,
                                           String returnReason, String auditNote) {
            lastReturnedSubmissionId = submissionId;
            lastSubmissionStatus = status;
            returnedSubmissionIds.add(submissionId);
            returnReasons.put(submissionId, returnReason);
            submissions = submissions.stream()
                    .map(item -> item != null && submissionId.equals(item.submissionId())
                            ? new Submission(item.submissionId(), item.taskId(), item.documentId(),
                            item.round(), item.roundId(), item.annotatorId(), item.submittedAt(),
                            item.guideVersion(), item.content(), status, returnReason)
                            : item)
                    .toList();
        }
    }

    private static final class FakeAdjudicationRepository implements AdjudicationRepository {
        private List<AdjudicationRecord> decisionsByRound = List.of();
        private final Map<String, List<AdjudicationRecord>> decisionsByRoundMap = new HashMap<>();
        private final List<String> deletedDecisionRounds = new ArrayList<>();
        private final Map<String, ExpertQuestion> questions = new HashMap<>();
        private PageResult<ExpertQuestion> expertQuestions = new PageResult<>(List.of(), 0, 1, 20);
        private List<DiagramReview> reviews = List.of();
        private final Map<String, List<DiagramReview>> reviewsByDocument = new HashMap<>();
        private Optional<FinalVersion> finalVersion = Optional.empty();
        private final Map<String, FinalVersion> finalVersions = new HashMap<>();
        private final List<FinalVersion> savedFinalVersions = new ArrayList<>();
        private AdjudicationRecord lastDecision;
        private ExpertQuestion lastQuestion;
        private ExpertReply lastReply;
        private DiagramReview lastReview;
        private FinalVersion lastFinalVersion;
        private QuestionStatus lastQuestionStatus;
        private String confirmedTaskId;
        private String confirmedBy;
        private int confirmCalls;
        private String lastExpertQuestionExpertId;
        private QuestionStatus lastExpertQuestionStatus;
        private int lastExpertQuestionPage;
        private int lastExpertQuestionSize;
        private List<ExpertQuestion> expertQuestionsByTask = List.of();
        private String lastTaskExpertQuestionTaskId;
        private QuestionStatus lastTaskExpertQuestionStatus;
        private int questionSaves;
        private AdjudicationRecord lastUpdatedDecision;
        private DataConflictException saveDecisionError;
        private DataConflictException saveExpertReplyError;

        @Override
        public String saveDecision(AdjudicationRecord record) {
            if (saveDecisionError != null) {
                throw saveDecisionError;
            }
            lastDecision = record;
            decisionsByRound = new ArrayList<>(decisionsByRound);
            decisionsByRound.add(record);
            return "dec-1";
        }

        @Override
        public void updateDecision(AdjudicationRecord record) {
            lastUpdatedDecision = record;
            decisionsByRound = decisionsByRound.stream()
                    .map(item -> item != null && record.conflictId().equals(item.conflictId())
                            ? record : item)
                    .toList();
        }

        @Override
        public List<AdjudicationRecord> findDecisions(String taskId, String documentId, RoundType round) {
            throw new AssertionError("must use findDecisionsByRound");
        }

        @Override
        public List<AdjudicationRecord> findDecisionsByRound(String roundId) {
            return decisionsByRoundMap.getOrDefault(roundId, decisionsByRound);
        }

        @Override
        public void deleteDecisionsByRound(String roundId) {
            deletedDecisionRounds.add(roundId);
            decisionsByRoundMap.put(roundId, List.of());
            decisionsByRound = decisionsByRound.stream()
                    .filter(record -> record == null || !roundId.equals(record.roundId()))
                    .toList();
        }

        @Override
        public String saveExpertQuestion(ExpertQuestion question) {
            lastQuestion = question;
            questionSaves++;
            questions.put("q-1", question);
            return "q-1";
        }

        @Override
        public Optional<ExpertQuestion> findExpertQuestion(String questionId) {
            return Optional.ofNullable(questions.get(questionId));
        }

        @Override
        public PageResult<ExpertQuestion> findExpertQuestions(String expertId, QuestionStatus status, int page, int size) {
            lastExpertQuestionExpertId = expertId;
            lastExpertQuestionStatus = status;
            lastExpertQuestionPage = page;
            lastExpertQuestionSize = size;
            return expertQuestions;
        }

        @Override
        public List<ExpertQuestion> findExpertQuestionsByTask(String taskId, QuestionStatus status) {
            lastTaskExpertQuestionTaskId = taskId;
            lastTaskExpertQuestionStatus = status;
            return expertQuestionsByTask.stream()
                    .filter(question -> taskId.equals(question.taskId()))
                    .filter(question -> status == null || question.status() == status)
                    .toList();
        }

        @Override
        public Optional<ExpertQuestion> findPendingExpertQuestion(String taskId, String conflictId) {
            return questions.values().stream()
                    .filter(question -> taskId.equals(question.taskId()))
                    .filter(question -> conflictId.equals(question.conflictId()))
                    .filter(question -> question.roundId() == null)
                    .filter(question -> question.status() == QuestionStatus.PENDING)
                    .findFirst();
        }

        @Override
        public Optional<ExpertQuestion> findPendingExpertQuestionByRound(String roundId, String conflictId) {
            return questions.values().stream()
                    .filter(question -> roundId.equals(question.roundId()))
                    .filter(question -> conflictId.equals(question.conflictId()))
                    .filter(question -> question.status() == QuestionStatus.PENDING)
                    .findFirst();
        }

        @Override
        public List<ExpertQuestion> findExpertQuestionsByRound(String roundId) {
            return questions.values().stream()
                    .filter(question -> roundId.equals(question.roundId()))
                    .toList();
        }

        @Override
        public String saveExpertReply(ExpertReply reply) {
            if (saveExpertReplyError != null) {
                throw saveExpertReplyError;
            }
            lastReply = reply;
            return "rep-1";
        }

        @Override
        public Optional<ExpertReply> findLatestExpertReply(String questionId) {
            if (lastReply == null || !questionId.equals(lastReply.questionId())) {
                return Optional.empty();
            }
            return Optional.of(lastReply);
        }

        @Override
        public Optional<ExpertReply> findExpertReply(String replyId) {
            if (lastReply == null || !replyId.equals(lastReply.replyId())) {
                return Optional.empty();
            }
            return Optional.of(lastReply);
        }

        @Override
        public void updateQuestionStatus(String questionId, QuestionStatus status) {
            lastQuestionStatus = status;
        }

        @Override
        public List<DiagramReview> findDiagramReviews(String taskId, String documentId) {
            return reviewsByDocument.getOrDefault(taskId + ":" + documentId, reviews);
        }

        @Override
        public void saveDiagramReview(DiagramReview review) {
            lastReview = review;
            reviewsByDocument.compute(review.taskId() + ":" + review.documentId(), (key, existing) -> {
                List<DiagramReview> updated = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
                updated.add(review);
                return updated;
            });
        }

        @Override
        public void deleteDiagramReviews(String taskId, String documentId) {
            reviewsByDocument.remove(taskId + ":" + documentId);
            reviews = List.of();
        }

        @Override
        public void deleteFinalVersions(String taskId, String documentId, VersionType versionType) {
            finalVersions.remove(taskId + ":" + documentId);
            if (finalVersion.isPresent()
                    && taskId.equals(finalVersion.get().taskId())
                    && documentId.equals(finalVersion.get().documentId())
                    && versionType == finalVersion.get().versionType()) {
                finalVersion = Optional.empty();
            }
        }

        @Override
        public String saveFinalVersion(FinalVersion version) {
            lastFinalVersion = version;
            savedFinalVersions.add(version);
            finalVersions.put(version.taskId() + ":" + version.documentId(), version);
            return "fv-" + savedFinalVersions.size();
        }

        @Override
        public Optional<FinalVersion> findFinalVersion(String taskId, String documentId) {
            FinalVersion value = finalVersions.get(taskId + ":" + documentId);
            return value == null ? finalVersion : Optional.of(value);
        }

        @Override
        public Optional<FinalVersion> findFinalVersion(String taskId, String documentId, VersionType versionType) {
            return findFinalVersion(taskId, documentId);
        }

        @Override
        public Optional<FinalVersion> findFinalVersionByRound(String roundId, VersionType versionType) {
            Optional<FinalVersion> found = finalVersions.values().stream()
                    .filter(version -> roundId.equals(version.roundId()))
                    .findFirst();
            return found.isPresent() ? found : finalVersion;
        }

        @Override
        public void confirmTask(String taskId, String confirmerId, LocalDateTime time) {
            confirmedTaskId = taskId;
            confirmedBy = confirmerId;
            confirmCalls++;
        }
    }

    private static final class FakeAdjudicationRule implements AdjudicationRule {
        private Agreement agreement = new Agreement(100.0, 0.0, List.of());
        private List<DiffItem> classify = List.of();
        private boolean aboveEighty = true;
        private List<String> finalIssues = List.of();
        private int differenceCalls;
        private int aboveCalls;

        @Override
        public Agreement difference(String a, String b, RoundType round) {
            differenceCalls++;
            return agreement;
        }

        @Override
        public List<DiffItem> classify(String a, String b, RoundType round) {
            return classify;
        }

        @Override
        public boolean aboveEighty(Agreement agreement) {
            aboveCalls++;
            return aboveEighty;
        }

        @Override
        public List<String> fourPrinciples(List<DiffItem> cutConflicts) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> checkFinalVersion(List<AdjudicationRecord> decisions, List<DiagramReview> reviews,
                                              CutVersion unifiedCut) {
            return finalIssues;
        }

        @Override
        public boolean singleAnnotator(int submissionCount) {
            return submissionCount < 2;
        }
    }

    private static final class FakeIntervalRule implements IntervalRule {
        private IntervalResult result = new IntervalResult(100.0, 0.0, List.of());
        private List<IntervalAnnotation> lastAnnotations = List.of();

        @Override
        public IntervalResult analyze(List<IntervalAnnotation> annotations, String documentText) {
            lastAnnotations = annotations;
            return result;
        }
    }

    private static final class FakeNotificationService implements NotificationService {
        private String receiverId;
        private String content;
        private String type;
        private int calls;

        @Override
        public String sendInApp(String receiverId, String content, String type) {
            this.receiverId = receiverId;
            this.content = content;
            this.type = type;
            this.calls++;
            return "n-" + calls;
        }

        @Override
        public boolean sendMail(String receiver, String subject, String content) {
            return false;
        }
    }

    private static final class FakeDiagramRule implements DiagramRule {
        private List<String> consistency = List.of();
        private int checkCalls;

        @Override
        public List<String> checkConsistency(Diagram diagram, List<Relation> relations) {
            checkCalls++;
            return consistency;
        }

        @Override
        public Diagram generate(List<Relation> relations) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String symbol(String relationType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public DiagramLayout layout(List<Relation> relations) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Agreement compareDiagrams(Diagram a, Diagram b) {
            throw new UnsupportedOperationException();
        }
    }
}
