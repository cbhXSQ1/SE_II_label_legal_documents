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
import com.seii.legal.data.entity.AccountChangeLog;
import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Draft;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.Proposition;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskAssignment;
import com.seii.legal.data.entity.TaskChangeLog;
import com.seii.legal.data.entity.TaskProgress;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.annotation.LoadAnnotationView;
import com.seii.legal.function.dto.annotation.SaveDraftCommand;
import com.seii.legal.function.dto.annotation.SaveDraftView;
import com.seii.legal.function.dto.annotation.SubmitCommand;
import com.seii.legal.function.dto.annotation.SubmitView;
import com.seii.legal.function.support.AnnotationPayloadAdapter;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.RoundPolicy;
import com.seii.legal.rule.annotation.DiagramRule;
import com.seii.legal.rule.annotation.ElementRule;
import com.seii.legal.rule.annotation.RelationRule;
import com.seii.legal.rule.annotation.SegmentationRule;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.task.TaskRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnnotationAppServiceTest {

    private static final String TIME_PATTERN = "\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}";

    private final FakeSessionRepository sessions = new FakeSessionRepository();
    private final FakeAccountRepository accounts = new FakeAccountRepository();
    private final FakeTaskRepository tasks = new FakeTaskRepository();
    private final FakeAnnotationRepository annotations = new FakeAnnotationRepository();
    private final FakeIdentityRule identities = new FakeIdentityRule();
    private final FakeTaskRule taskRuleFake = new FakeTaskRule();
    private final FakeSegmentationRule segmentationRuleFake = new FakeSegmentationRule();
    private final FakeElementRule elementRuleFake = new FakeElementRule();
    private final FakeRelationRule relationRuleFake = new FakeRelationRule();
    private final FakeDiagramRule diagramRuleFake = new FakeDiagramRule();
    private final ObjectMapper mapper = new ObjectMapper();
    private final AnnotationPayloadAdapter adapter = new AnnotationPayloadAdapter(mapper);
    private final AuthActionTemplate authTemplate =
            new AuthActionTemplate(sessions, accounts, identities);
    private final RoundPolicy roundPolicy = new RoundPolicy();
    private final AnnotationAppService service = new AnnotationAppService(
            authTemplate, tasks, annotations, null, roundPolicy, taskRuleFake,
            segmentationRuleFake, elementRuleFake, relationRuleFake, diagramRuleFake, adapter);

    @BeforeEach
    void setUp() {
        sessions.saved.put("cred-1", new LoginUser("u1", SystemType.ANNOTATION,
                IdentityType.ANNOTATOR, "cred-1", LocalDateTime.now().plusHours(1)));
        accounts.account = new Account("u1", "alice", "pw", "Alice", "课程组",
                AccountStatus.ENABLED, List.of(new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION)));
        tasks.tasks.put("t1", task(TaskStatus.PUBLISHED, List.of("u1")));
        tasks.rounds.add(new TaskRound("r-cut", "t1", "d1", RoundType.CUTTING, 1,
                "OPEN", LocalDateTime.now(), null));
    }

    @Test
    void loadReturnsDraftContentAndCurrentCuttingRound() {
        annotations.drafts.add(new Draft("t1", "d1", "u1", "r-cut",
                adapter.listToJson(pieces()), adapter.listToJson(segments()),
                adapter.listToJson(relationPayload()), adapter.listToJson(diagramPayload()),
                LocalDateTime.now()));

        AppResult<LoadAnnotationView> result = service.load("cred-1", "t1", "d1");

        assertTrue(result.success());
        assertFalse(result.data().submitted());
        assertEquals("CUTTING", result.data().round());
        assertEquals("s1", result.data().content().pieces().get(0).get("id"));
        assertEquals("P1", result.data().content().segments().get(0).get("id"));
        assertEquals(1, result.data().content().relations().size());
        assertEquals(1, result.data().content().diagram().size());
        assertEquals("r-cut", annotations.lastDraftRoundId);
    }

    @Test
    void loadSubmissionFromCurrentRoundIsReadOnlyAndAuthoritative() {
        String content = adapter.toStorageJson(new AnnotationPayloadAdapter.AnnotationContent(
                List.of(Map.of("id", "submitted-piece")), segments(), List.of(), List.of()), null);
        annotations.submissions.add(new Submission("s0", "t1", "d1", RoundType.CUTTING, "r-cut",
                "u1", LocalDateTime.now(), "v1", content, SubmissionStatus.SUBMITTED, null));
        annotations.drafts.add(new Draft("t1", "d1", "u1", "r-cut",
                adapter.listToJson(pieces()), adapter.listToJson(segments()),
                adapter.listToJson(relationPayload()), adapter.listToJson(diagramPayload()),
                LocalDateTime.now()));

        AppResult<LoadAnnotationView> result = service.load("cred-1", "t1", "d1");

        assertTrue(result.success());
        assertTrue(result.data().submitted());
        assertEquals("submitted-piece", result.data().content().pieces().get(0).get("id"));
        assertEquals("CUTTING", result.data().round());
        assertEquals("r-cut", annotations.lastSubmissionRoundId);
    }

    @Test
    void loadRejectsMissingSession() {
        AppResult<LoadAnnotationView> result = service.load("bad", "t1", "d1");

        assertFalse(result.success());
        assertEquals("登录已失效，请重新登录", result.message());
    }

    @Test
    void loadRejectsDisabledAccount() {
        identities.enabled = false;

        AppResult<LoadAnnotationView> result = service.load("cred-1", "t1", "d1");

        assertFalse(result.success());
        assertEquals("账号已停用，请联系管理员", result.message());
    }

    @Test
    void loadRejectsNonAnnotatorIdentity() {
        sessions.saved.put("cred-1", new LoginUser("u1", SystemType.ANNOTATION,
                IdentityType.ARBITER, "cred-1", LocalDateTime.now().plusHours(1)));

        AppResult<LoadAnnotationView> result = service.load("cred-1", "t1", "d1");

        assertFalse(result.success());
        assertEquals("只有本任务标注员可以标注", result.message());
    }

    @Test
    void loadRejectsTaskNotAssignedToAccount() {
        tasks.tasks.put("t1", task(TaskStatus.PUBLISHED, List.of("u2")));

        AppResult<LoadAnnotationView> result = service.load("cred-1", "t1", "d1");

        assertFalse(result.success());
        assertEquals("只有本任务标注员可以标注", result.message());
    }

    @Test
    void loadAllowsInvolvedArbiterToReadSubmittedContent() {
        sessions.saved.put("cred-arb", new LoginUser("u1", SystemType.ANNOTATION,
                IdentityType.ARBITER, "cred-arb", LocalDateTime.now().plusHours(1)));
        identities.roles.add(IdentityType.ARBITER);
        tasks.tasks.put("t1", new AnnotationTask("t1", SystemType.ANNOTATION, "任务", "说明",
                LocalDateTime.now().plusDays(1), "v1", List.of("d1"), List.of("u2"), "u1",
                TaskStatus.PUBLISHED, true, "mgr", LocalDateTime.now(), null));
        String content = adapter.toStorageJson(new AnnotationPayloadAdapter.AnnotationContent(
                List.of(Map.of("id", "arb-piece")), segments(), List.of(), List.of()), null);
        annotations.submissions.add(new Submission("s0", "t1", "d1", RoundType.CUTTING, "r-cut",
                "u2", LocalDateTime.now(), "v1", content, SubmissionStatus.SUBMITTED, null));

        AppResult<LoadAnnotationView> result = service.load("cred-arb", "t1", "d1");

        assertTrue(result.success());
        assertTrue(result.data().submitted());
        assertEquals("arb-piece", result.data().content().pieces().get(0).get("id"));
        assertEquals("CUTTING", result.data().round());
    }

    @Test
    void loadRejectsDraftTask() {
        tasks.tasks.put("t1", task(TaskStatus.DRAFT, List.of("u1")));

        AppResult<LoadAnnotationView> result = service.load("cred-1", "t1", "d1");

        assertFalse(result.success());
        assertEquals("任务尚未发布，不能进行标注", result.message());
    }

    @Test
    void saveDraftUsesCurrentRoundAndNestedContentWins() {
        AnnotationPayloadAdapter.AnnotationContent nested = new AnnotationPayloadAdapter.AnnotationContent(
                List.of(Map.of("id", "nested")), segments(), relationPayload(), diagramPayload());

        AppResult<SaveDraftView> result = service.saveDraft("cred-1",
                new SaveDraftCommand("t1", "d1", nested, pieces(), segments(),
                        relationPayload(), diagramPayload()));

        assertTrue(result.success());
        assertTrue(result.data().savedAt().matches(TIME_PATTERN));
        Draft draft = annotations.savedDraft;
        assertNotNull(draft);
        assertEquals("t1", draft.taskId());
        assertEquals("d1", draft.documentId());
        assertEquals("u1", draft.annotatorId());
        assertEquals("r-cut", draft.roundId());
        assertTrue(draft.cutJson().contains("nested"));
        assertFalse(draft.cutJson().contains("flat"));
        assertTrue(draft.elementsJson().contains("P1"));
        assertTrue(draft.relationsJson().contains("R1"));
        assertTrue(draft.diagramJson().contains("dg1"));
    }

    @Test
    void saveDraftAcceptsFlatPayload() {
        AppResult<SaveDraftView> result = service.saveDraft("cred-1",
                new SaveDraftCommand("t1", "d1", null, pieces(), segments(),
                        relationPayload(), diagramPayload()));

        assertTrue(result.success());
        assertTrue(annotations.savedDraft.cutJson().contains("s1"));
        assertTrue(annotations.savedDraft.elementsJson().contains("P1"));
    }

    @Test
    void saveDraftRejectsSubmittedRound() {
        annotations.submissions.add(new Submission("s0", "t1", "d1", RoundType.CUTTING, "r-cut",
                "u1", LocalDateTime.now(), "v1", "{}", SubmissionStatus.SUBMITTED, null));

        AppResult<SaveDraftView> result = service.saveDraft("cred-1",
                new SaveDraftCommand("t1", "d1", null, pieces(), segments(),
                        relationPayload(), diagramPayload()));

        assertFalse(result.success());
        assertEquals("本轮已经提交", result.message());
        assertNull(annotations.savedDraft);
    }

    @Test
    void saveDraftAllowsReturnedSubmission() {
        annotations.submissions.add(new Submission("s0", "t1", "d1", RoundType.CUTTING, "r-cut",
                "u1", LocalDateTime.now(), "v1", "{}", SubmissionStatus.RETURNED, "图示审查不通过"));

        AppResult<SaveDraftView> result = service.saveDraft("cred-1",
                new SaveDraftCommand("t1", "d1", null, pieces(), segments(),
                        relationPayload(), diagramPayload()));

        assertTrue(result.success(), result.message());
        assertNotNull(annotations.savedDraft);
    }

    @Test
    void saveDraftRejectsMissingCurrentRound() {
        tasks.rounds.clear();

        AppResult<SaveDraftView> result = service.saveDraft("cred-1",
                new SaveDraftCommand("t1", "d1", null, pieces(), segments(),
                        relationPayload(), diagramPayload()));

        assertFalse(result.success());
        assertEquals("当前轮次不存在", result.message());
    }

    @Test
    void submitCuttingRoundSavesSubmissionWithRequestId() {
        AppResult<SubmitView> result = service.submit("cred-1", submitCommand("req-1"));

        assertTrue(result.success());
        assertEquals("s1", result.data().submissionId());
        assertTrue(result.data().submittedAt().matches(TIME_PATTERN));
        assertEquals("req-1", annotations.savedRequestId);
        Submission saved = annotations.savedSubmission;
        assertNotNull(saved);
        assertNull(saved.submissionId());
        assertEquals("t1", saved.taskId());
        assertEquals("d1", saved.documentId());
        assertEquals(RoundType.CUTTING, saved.round());
        assertEquals("r-cut", saved.roundId());
        assertEquals("u1", saved.annotatorId());
        assertEquals("v1", saved.guideVersion());
        assertEquals(SubmissionStatus.SUBMITTED, saved.status());
        assertEquals(2, adapter.fromStorageJson(saved.content()).segments().size());
        assertEquals(1, annotations.savedCuts.size());
        assertEquals("r-cut", annotations.savedCuts.get(0).roundId());
        assertEquals(1, annotations.savedCuts.get(0).cutPoints().size());
        assertNotNull(result.data().cutVersionId());
        assertNull(result.data().elementVersionId());
        assertNull(result.data().diagramId());
        assertTrue(annotations.savedElements.isEmpty());
    }

    @Test
    void submitDoesNotAdvanceTaskUntilEveryAnnotatorSubmitted() {
        tasks.tasks.put("t1", task(TaskStatus.PUBLISHED, List.of("u1", "u2")));

        AppResult<SubmitView> result = service.submit("cred-1", submitCommand("req-1"));

        assertTrue(result.success());
        assertNull(tasks.updatedStatus);
    }

    @Test
    void submitAdvancesTaskWhenAllAnnotatorsAndDocumentsSubmitted() {
        tasks.tasks.put("t1", task(TaskStatus.PUBLISHED, List.of("u1", "u2")));
        annotations.submissions.add(new Submission("s0", "t1", "d1", RoundType.CUTTING, "r-cut",
                "u2", LocalDateTime.now(), "v1", "{}", SubmissionStatus.SUBMITTED, null));

        AppResult<SubmitView> result = service.submit("cred-1", submitCommand("req-1"));

        assertTrue(result.success());
        assertEquals("t1", tasks.updatedTaskId);
        assertEquals(TaskStatus.CUTTING_PENDING, tasks.updatedStatus);
    }

    @Test
    void submitRejectsAfterDeadline() {
        taskRuleFake.canSubmit = false;

        AppResult<SubmitView> result = service.submit("cred-1", submitCommand("req-1"));

        assertFalse(result.success());
        assertEquals("已过截止时间，不能提交", result.message());
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitRejectsInvalidTaskStatusTransition() {
        taskRuleFake.nextStatus = null;

        AppResult<SubmitView> result = service.submit("cred-1", submitCommand("req-1"));

        assertFalse(result.success());
        assertEquals("当前任务状态不能提交", result.message());
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitCuttingRoundRejectsUncutPositions() {
        segmentationRuleFake.uncut = List.of(3);

        AppResult<SubmitView> result = service.submit("cred-1", submitCommand("req-1"));

        assertFalse(result.success());
        assertEquals("未完成项：存在未切分位置", result.message());
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitCuttingRoundRejectsEmptySegments() {
        AppResult<SubmitView> result = service.submit("cred-1",
                new SubmitCommand("t1", "d1", null, null, pieces(), List.of(),
                        List.of(), List.of(), "req-1"));

        assertFalse(result.success());
        assertEquals("未完成项：尚未切分", result.message());
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitStructuredRoundRejectsUnassignedElements() {
        useStructuredRound();
        elementRuleFake.unassigned = List.of("P2");

        AppResult<SubmitView> result = service.submit("cred-1", structuredSubmitCommand("req-1"));

        assertFalse(result.success());
        assertEquals("未完成项：存在未分配要素：P2", result.message());
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitStructuredRoundRejectsMatchingRelationWithWrongOperandTypes() {
        useStructuredRound();
        List<Map<String, Object>> generalSegments = List.of(
                Map.of("id", "P1", "text", "依法成立的合同，", "type", "GF"),
                Map.of("id", "P2", "text", "自成立时生效。", "type", "GM-L"));
        List<Map<String, Object>> relation = List.of(
                Map.of("id", "R1", "type", "M", "members", List.of("P1", "P2"), "formal", "M(P1, P2)"));

        AppResult<SubmitView> result = service.submit("cred-1",
                new SubmitCommand("t1", "d1", null, null, pieces(), generalSegments,
                        relation, diagramPayload(), "req-m-invalid"));

        assertFalse(result.success());
        assertTrue(result.message().contains("匹配关系 M 需要连接“个别判断 → 一般判断”：R1"), result.message());
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitStructuredRoundAcceptsMatchingRelationFromIndividualToGeneral() {
        useStructuredRound();
        taskRuleFake.nextStatus = TaskStatus.STRUCTURED_PENDING;
        List<Map<String, Object>> relation = List.of(
                Map.of("id", "R1", "type", "M", "members", List.of("P1", "P2"), "formal", "M(P1, P2)"));

        AppResult<SubmitView> result = service.submit("cred-1",
                new SubmitCommand("t1", "d1", null, null, pieces(), segments(),
                        relation, diagramPayload(), "req-m-valid"));

        assertTrue(result.success());
        assertEquals(1, annotations.savedRelations.get(result.data().relationVersionId()).size());
    }

    @Test
    void submitStructuredRoundRejectsIsolatedPropositions() {
        useStructuredRound();
        relationRuleFake.isolated = List.of("P3");

        AppResult<SubmitView> result = service.submit("cred-1", structuredSubmitCommand("req-1"));

        assertFalse(result.success());
        assertEquals("未完成项：存在孤立命题：P3", result.message());
        assertEquals(List.of("P1", "P2"), relationRuleFake.lastPropositionIds);
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitStructuredRoundRejectsInconsistentDiagram() {
        useStructuredRound();
        diagramRuleFake.errors = List.of("缺少边");

        AppResult<SubmitView> result = service.submit("cred-1", structuredSubmitCommand("req-1"));

        assertFalse(result.success());
        assertEquals("未完成项：图示不一致：缺少边", result.message());
        assertNotNull(diagramRuleFake.lastDiagram);
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitStructuredRoundRejectsChangedCut() {
        useStructuredRound();
        List<Map<String, Object>> changedSegments = List.of(
                Map.of("id", "P1", "text", "依法成立", "type", "SM"),
                Map.of("id", "P2", "text", "的合同，自成立时生效。", "type", "GF"));

        AppResult<SubmitView> result = service.submit("cred-1",
                new SubmitCommand("t1", "d1", null, null, pieces(), changedSegments,
                        relationPayload(), diagramPayload(), "req-changed-cut"));

        assertFalse(result.success());
        assertEquals("标注必须使用统一切分，不能修改切分", result.message());
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitStructuredRoundSucceedsWhenComplete() {
        useStructuredRound();
        taskRuleFake.nextStatus = TaskStatus.STRUCTURED_PENDING;

        AppResult<SubmitView> result = service.submit("cred-1", structuredSubmitCommand("req-1"));

        assertTrue(result.success());
        assertEquals(RoundType.STRUCTURED, annotations.savedSubmission.round());
        assertEquals("r-str", annotations.savedSubmission.roundId());
        assertNotNull(result.data().cutVersionId());
        assertNotNull(result.data().elementVersionId());
        assertNotNull(result.data().relationVersionId());
        assertNotNull(result.data().diagramId());
        assertEquals(2, annotations.savedElements.get(result.data().elementVersionId()).size());
        assertEquals(1, annotations.savedRelations.get(result.data().relationVersionId()).size());
        // 标注员提交的图示原样保存，作为裁定员的参考结构。
        assertEquals(2, annotations.savedDiagrams.get(result.data().diagramId()).nodes().size());
    }

    @Test
    void submitStructuredRoundRejectsEmptyDiagramBeforePersisting() {
        useStructuredRound();
        SubmitCommand command = new SubmitCommand("t1", "d1", null, null, pieces(), segments(),
                relationPayload(), List.of(Map.of("id", "dg-empty")), "req-1");

        AppResult<SubmitView> result = service.submit("cred-1", command);

        assertFalse(result.success());
        assertEquals("图示内容为空，请重新生成", result.message());
        assertNull(annotations.savedSubmission);
        assertTrue(annotations.savedCuts.isEmpty());
        assertTrue(annotations.savedElements.isEmpty());
        assertTrue(annotations.savedRelations.isEmpty());
        assertTrue(annotations.savedDiagrams.isEmpty());
    }

    @Test
    void loadReturnsPersistedDiagramIdForReview() {
        useStructuredRound();
        taskRuleFake.nextStatus = TaskStatus.STRUCTURED_PENDING;
        service.submit("cred-1", structuredSubmitCommand("req-1"));

        AppResult<LoadAnnotationView> result = service.load("cred-1", "t1", "d1");

        assertTrue(result.success());
        assertTrue(result.data().submitted());
        assertEquals("dg-0", result.data().diagramId());
    }

    @Test
    void submitRejectsBlankRequestId() {
        AppResult<SubmitView> result = service.submit("cred-1", submitCommand(" "));

        assertFalse(result.success());
        assertEquals("缺少请求标识", result.message());
        assertNull(annotations.savedSubmission);
    }

    @Test
    void submitRejectsMissingCurrentRound() {
        tasks.rounds.clear();

        AppResult<SubmitView> result = service.submit("cred-1", submitCommand("req-1"));

        assertFalse(result.success());
        assertEquals("当前轮次不存在", result.message());
    }

    @Test
    void submitMapsDataConflictToFailure() {
        annotations.saveSubmissionError = new DataConflictException("本轮已经提交");

        AppResult<SubmitView> result = service.submit("cred-1", submitCommand("req-1"));

        assertFalse(result.success());
        assertEquals("本轮已经提交", result.message());
    }

    @Test
    void submitRejectsNonAnnotator() {
        sessions.saved.put("cred-1", new LoginUser("u1", SystemType.ANNOTATION,
                IdentityType.ARBITER, "cred-1", LocalDateTime.now().plusHours(1)));

        AppResult<SubmitView> result = service.submit("cred-1", submitCommand("req-1"));

        assertFalse(result.success());
        assertEquals("只有本任务标注员可以标注", result.message());
        assertNull(annotations.savedSubmission);
    }

    @Test
    void loadAndSubmitDirectStructuredRoundSucceedWithoutUnifiedCut() {
        TaskWorkflow direct = TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, false);
        tasks.tasks.put("t1", new AnnotationTask("t1", SystemType.ANNOTATION, "免切分任务", "说明",
                LocalDateTime.now().plusDays(1), "v1", List.of("d1"), List.of("u1"), "arb",
                TaskStatus.CUTTING_CONFIRMED, true, "mgr", LocalDateTime.now(), null, direct));
        tasks.rounds.clear();
        tasks.rounds.add(new TaskRound("r-direct", "t1", "d1", RoundType.STRUCTURED, 1,
                "OPEN", LocalDateTime.now(), null));
        taskRuleFake.nextStatus = TaskStatus.STRUCTURED_PENDING;

        DocumentRepository docRepo = (DocumentRepository) java.lang.reflect.Proxy.newProxyInstance(
                DocumentRepository.class.getClassLoader(),
                new Class<?>[]{DocumentRepository.class},
                (proxy, method, args) -> {
                    if ("findById".equals(method.getName()) && "d1".equals(args[0])) {
                        return Optional.of(new Document("d1", "测试文书", "案号1", "原始判决书",
                                "全文", "f1", "mgr", LocalDateTime.now(), "ALL",
                                SystemType.ANNOTATION, "依法成立的合同受法律保护。被告违约应承担责任。", "本院认为"));
                    }
                    return Optional.empty();
                });
        AnnotationAppService directService = new AnnotationAppService(
                authTemplate, tasks, annotations, docRepo, roundPolicy, taskRuleFake,
                segmentationRuleFake, elementRuleFake, relationRuleFake, diagramRuleFake, adapter);

        AppResult<LoadAnnotationView> loaded = directService.load("cred-1", "t1", "d1");
        assertTrue(loaded.success());
        assertEquals("STRUCTURED", loaded.data().round());
        assertEquals(2, loaded.data().content().segments().size());

        AppResult<SubmitView> submitted = directService.submit("cred-1", structuredSubmitCommand("req-direct"));
        assertTrue(submitted.success());
        assertEquals("r-direct", annotations.savedSubmission.roundId());
    }

    @Test
    void submitReopenedStructuredRoundFallsBackToHistoricalUnifiedCut() {
        tasks.tasks.put("t1", task(TaskStatus.REOPENED, List.of("u1")));
        tasks.rounds.clear();
        tasks.rounds.add(new TaskRound("r-str", "t1", "d1", RoundType.STRUCTURED, 1,
                "CLOSED", LocalDateTime.now().minusHours(1), LocalDateTime.now().minusMinutes(30)));
        tasks.rounds.add(new TaskRound("r-str-2", "t1", "d1", RoundType.STRUCTURED, 2,
                "OPEN", LocalDateTime.now().minusMinutes(10), null));
        taskRuleFake.nextStatus = TaskStatus.STRUCTURED_PENDING;

        AppResult<SubmitView> result = service.submit("cred-1", structuredSubmitCommand("req-reopened"));

        assertTrue(result.success());
        assertEquals("r-str-2", annotations.savedSubmission.roundId());
        assertEquals(RoundType.STRUCTURED, annotations.savedSubmission.round());
    }

    @Test
    void saveDraftAndSubmitRejectOverlongCutAndElementReasons() {
        List<Map<String, Object>> longCutSegments = List.of(
                Map.of("id", "P1", "text", "原告与被告的合同", "cutReason", "理".repeat(501)),
                Map.of("id", "P2", "text", "自成立时生效", "cutReason", "理"));
        AppResult<SaveDraftView> draftCut = service.saveDraft("cred-1",
                new SaveDraftCommand("t1", "d1", null, pieces(), longCutSegments, null, null));
        assertFalse(draftCut.success());
        assertTrue(draftCut.message().contains("切分理由不能超过 500 个字符"), draftCut.message());
        assertNull(annotations.savedDraft);

        AppResult<SubmitView> submitCut = service.submit("cred-1",
                new SubmitCommand("t1", "d1", null, null, pieces(), longCutSegments,
                        List.of(), List.of(), "req-cut-long"));
        assertFalse(submitCut.success());
        assertTrue(submitCut.message().contains("切分理由不能超过 500 个字符"), submitCut.message());
        assertNull(annotations.savedSubmission);

        List<Map<String, Object>> longElementSegments = List.of(
                Map.of("id", "P1", "text", "原告与被告的合同", "type", "SM", "reason", "由".repeat(501)),
                Map.of("id", "P2", "text", "自成立时生效", "type", "GF", "reason", "由"));
        AppResult<SaveDraftView> draftElement = service.saveDraft("cred-1",
                new SaveDraftCommand("t1", "d1", null, pieces(), longElementSegments, null, null));
        assertFalse(draftElement.success());
        assertTrue(draftElement.message().contains("标注理由不能超过 500 个字符"), draftElement.message());

        useStructuredRound();
        AppResult<SubmitView> submitElement = service.submit("cred-1",
                new SubmitCommand("t1", "d1", null, null, pieces(), longElementSegments,
                        relationPayload(), diagramPayload(), "req-element-long"));
        assertFalse(submitElement.success());
        assertTrue(submitElement.message().contains("标注理由不能超过 500 个字符"), submitElement.message());
        assertNull(annotations.savedSubmission);

        List<Map<String, Object>> boundarySegments = List.of(
                Map.of("id", "P1", "text", "原告与被告的合同", "type", "SM", "reason", "由".repeat(500)),
                Map.of("id", "P2", "text", "自成立时生效", "type", "GF", "reason", "由"));
        AppResult<SaveDraftView> boundary = service.saveDraft("cred-1",
                new SaveDraftCommand("t1", "d1", null, pieces(), boundarySegments, null, null));
        assertTrue(boundary.success(), boundary.message());
        assertNotNull(annotations.savedDraft);
    }

    private void useStructuredRound() {
        tasks.tasks.put("t1", task(TaskStatus.CUTTING_CONFIRMED, List.of("u1")));
        tasks.rounds.clear();
        tasks.rounds.add(new TaskRound("r-str", "t1", "d1", RoundType.STRUCTURED, 1,
                "OPEN", LocalDateTime.now(), null));
    }

    private SubmitCommand submitCommand(String requestId) {
        // FR-SUBMIT-02：切分轮只允许切分线和段落，不携带要素类型/关系/图示。
        return new SubmitCommand("t1", "d1", null, null, pieces(), cuttingSegments(),
                List.of(), List.of(), requestId);
    }

    private SubmitCommand structuredSubmitCommand(String requestId) {
        return new SubmitCommand("t1", "d1", null, null, pieces(), segments(),
                relationPayload(), diagramPayload(), requestId);
    }

    private static List<Map<String, Object>> cuttingSegments() {
        return List.of(
                Map.of("id", "P1", "text", "原告与被告的合同"),
                Map.of("id", "P2", "text", "自成立时生效"));
    }

    private AnnotationTask task(TaskStatus status, List<String> annotatorIds) {
        return new AnnotationTask("t1", SystemType.ANNOTATION, "任务", "说明",
                LocalDateTime.now().plusDays(1), "v1", List.of("d1"), annotatorIds, "arb",
                status, true, "mgr", LocalDateTime.now(), null);
    }

    private static List<Map<String, Object>> pieces() {
        return List.of(Map.of("id", "s1", "text", "依法成立的合同，自成立时生效。"));
    }

    private static List<Map<String, Object>> segments() {
        return List.of(
                Map.of("id", "P1", "text", "依法成立的合同，", "type", "SM"),
                Map.of("id", "P2", "text", "自成立时生效。", "type", "GF"));
    }

    private static List<Map<String, Object>> relationPayload() {
        return List.of(Map.of("id", "R1", "type", "S", "members", List.of("P1", "P2"),
                "formal", "S(P1, P2)"));
    }

    private static List<Map<String, Object>> diagramPayload() {
        return List.of(Map.of(
                "id", "dg1",
                "nodes", List.of(Map.of("id", "P1", "x", 10, "y", 20)),
                "relNodes", List.of(Map.of("id", "n1", "kind", "support", "x", 30, "y", 40)),
                "edges", List.of(Map.of("from", "P1", "to", "n1", "arrow", false))));
    }

    private static final class FakeSessionRepository implements SessionRepository {
        private final Map<String, LoginUser> saved = new HashMap<>();

        @Override
        public String save(LoginUser user) {
            saved.put(user.credential(), user);
            return user.credential();
        }

        @Override
        public Optional<LoginUser> findByCredential(String credential) {
            return Optional.ofNullable(saved.get(credential));
        }

        @Override
        public void delete(String credential) {
            saved.remove(credential);
        }
    }

    private static final class FakeAccountRepository implements AccountRepository {
        private Account account;

        @Override
        public Optional<Account> findById(String accountId) {
            return account != null && account.accountId().equals(accountId)
                    ? Optional.of(account) : Optional.empty();
        }

        @Override
        public Optional<Account> findByAccount(String login) {
            return account != null && account.account().equals(login)
                    ? Optional.of(account) : Optional.empty();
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
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveRoles(String accountId, List<Role> roles, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveChangeLog(AccountChangeLog log) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeTaskRepository implements TaskRepository {
        private final Map<String, AnnotationTask> tasks = new HashMap<>();
        private final List<TaskRound> rounds = new ArrayList<>();
        private TaskStatus updatedStatus;
        private String updatedTaskId;

        @Override
        public String save(AnnotationTask task) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<AnnotationTask> findById(String taskId) {
            return Optional.ofNullable(tasks.get(taskId));
        }

        @Override
        public void update(String taskId, AnnotationTask changes, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateStatus(String taskId, TaskStatus status, String operatorId, LocalDateTime time) {
            updatedTaskId = taskId;
            updatedStatus = status;
        }

        @Override
        public void saveAssignment(String taskId, List<String> annotatorIds, String arbiterId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<TaskAssignment> findAssignment(String taskId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveRound(TaskRound round) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<TaskRound> findRound(String roundId) {
            return rounds.stream().filter(r -> r.roundId().equals(roundId)).findFirst();
        }

        @Override
        public Optional<TaskRound> findCurrentRound(String taskId, String documentId, RoundType type) {
            return rounds.stream()
                    .filter(r -> r.taskId().equals(taskId)
                            && r.documentId().equals(documentId)
                            && r.type() == type
                            && r.closedAt() == null)
                    .findFirst();
        }

        @Override
        public List<TaskRound> findRounds(String taskId, String documentId) {
            return rounds.stream()
                    .filter(r -> r.taskId().equals(taskId) && r.documentId().equals(documentId))
                    .toList();
        }

        @Override
        public void closeRound(String roundId, LocalDateTime time) {
            throw new UnsupportedOperationException();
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
        public TaskProgress findProgress(String taskId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveChangeLog(TaskChangeLog log) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeAnnotationRepository implements AnnotationRepository {
        private final List<Draft> drafts = new ArrayList<>();
        private final List<Submission> submissions = new ArrayList<>();
        private Draft savedDraft;
        private Submission savedSubmission;
        private String savedRequestId;
        private RuntimeException saveSubmissionError;
        private String lastDraftRoundId;
        private String lastSubmissionRoundId;
        private final List<CutVersion> savedCuts = new ArrayList<>();
        private final Map<String, List<Element>> savedElements = new HashMap<>();
        private final Map<String, List<Relation>> savedRelations = new HashMap<>();
        private final Map<String, Diagram> savedDiagrams = new HashMap<>();
        private String nextVersionId = "v-1";

        @Override
        public String saveCutVersion(CutVersion version) {
            CutVersion saved = new CutVersion(nextVersionId, version.taskId(), version.documentId(),
                    version.annotatorId(), version.round(), version.roundId(),
                    version.cutPoints(), version.paragraphIds(), version.savedAt());
            savedCuts.add(saved);
            return saved.versionId();
        }

        @Override
        public Optional<CutVersion> findCutVersion(String versionId) {
            return savedCuts.stream().filter(cut -> cut.versionId().equals(versionId)).findFirst();
        }

        @Override
        public Optional<CutVersion> findCutVersion(String taskId, String documentId, String annotatorId, RoundType round) {
            return Optional.empty();
        }

        @Override
        public Optional<CutVersion> findCutVersionByRound(String roundId, String annotatorId) {
            Optional<CutVersion> existing = savedCuts.stream()
                    .filter(cut -> cut.roundId().equals(roundId)
                            && (annotatorId == null
                            ? cut.annotatorId() == null
                            : annotatorId.equals(cut.annotatorId())))
                    .reduce((first, second) -> second);
            if (existing.isPresent()) {
                return existing;
            }
            // 结构化轮测试的统一初始切分：两段文本的统一切分点为 8。
            if (annotatorId == null && "r-str".equals(roundId)) {
                return Optional.of(new CutVersion("seed-cut", "t1", "d1", null,
                        RoundType.STRUCTURED, "r-str", List.of("8"), List.of("P1", "P2"),
                        LocalDateTime.now()));
            }
            return Optional.empty();
        }

        @Override
        public String saveElements(String cutVersionId, List<Element> elements) {
            String versionId = "e-" + savedElements.size();
            savedElements.put(versionId, List.copyOf(elements));
            return versionId;
        }

        @Override
        public List<Element> findElements(String cutVersionId) {
            return List.of();
        }

        @Override
        public List<Element> findElementsByVersion(String elementVersionId) {
            return savedElements.getOrDefault(elementVersionId, List.of());
        }

        @Override
        public Optional<String> findLatestElementVersion(String cutVersionId) {
            return savedElements.keySet().stream().reduce((first, second) -> second);
        }

        @Override
        public String saveRelations(String elementVersionId, List<Relation> relations) {
            String versionId = "r-" + savedRelations.size();
            savedRelations.put(versionId, List.copyOf(relations));
            return versionId;
        }

        @Override
        public List<Relation> findRelations(String elementVersionId) {
            return List.of();
        }

        @Override
        public List<Relation> findRelationsByVersion(String relationVersionId) {
            return savedRelations.getOrDefault(relationVersionId, List.of());
        }

        @Override
        public Optional<String> findLatestRelationVersion(String elementVersionId) {
            return savedRelations.keySet().stream().reduce((first, second) -> second);
        }

        @Override
        public String saveDiagram(Diagram diagram) {
            String id = "dg-" + savedDiagrams.size();
            savedDiagrams.put(id, new Diagram(id, diagram.relationVersionId(), diagram.nodes(),
                    diagram.edges(), diagram.layout(), diagram.version(), diagram.reviewStatus(),
                    diagram.createdBy(), diagram.createdAt()));
            return id;
        }

        @Override
        public Optional<Diagram> findDiagram(String diagramId) {
            return Optional.ofNullable(savedDiagrams.get(diagramId));
        }

        @Override
        public Optional<Diagram> findDiagramByRelationVersion(String relationVersionId) {
            return savedDiagrams.values().stream()
                    .filter(diagram -> relationVersionId.equals(diagram.relationVersionId()))
                    .findFirst();
        }

        @Override
        public Optional<Diagram> findDiagramByRound(String roundId, String annotatorId) {
            return savedDiagrams.values().stream().findFirst();
        }

        @Override
        public Optional<Diagram> findDiagramInRound(String diagramId, String roundId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Diagram> findAuthoritativeDiagram(String roundId) {
            return Optional.empty();
        }

        @Override
        public void invalidateAuthoritativeDiagrams(String roundId) {
        }

        @Override
        public Optional<String> findElementVersionByRelationVersion(String relationVersionId) {
            return savedElements.keySet().stream().findFirst();
        }

        @Override
        public void saveDraft(Draft draft) {
            savedDraft = draft;
            drafts.add(draft);
        }

        @Override
        public Optional<Draft> findDraft(String taskId, String documentId, String annotatorId) {
            Optional<Draft> found = drafts.stream()
                    .filter(d -> d.taskId().equals(taskId)
                            && d.documentId().equals(documentId)
                            && d.annotatorId().equals(annotatorId))
                    .reduce((first, second) -> second);
            found.ifPresent(d -> lastDraftRoundId = d.roundId());
            return found;
        }

        @Override
        public Optional<Draft> findDraftByRound(String roundId, String annotatorId) {
            return drafts.stream()
                    .filter(d -> d.roundId().equals(roundId) && d.annotatorId().equals(annotatorId))
                    .reduce((first, second) -> second);
        }

        @Override
        public void deleteDraftByRound(String roundId, String annotatorId) {
            drafts.removeIf(d -> d.roundId().equals(roundId) && d.annotatorId().equals(annotatorId));
        }

        @Override
        public String saveSubmission(Submission submission, String requestId) {
            if (saveSubmissionError != null) {
                throw saveSubmissionError;
            }
            savedSubmission = submission;
            savedRequestId = requestId;
            String id = "s1";
            submissions.add(new Submission(id, submission.taskId(), submission.documentId(),
                    submission.round(), submission.roundId(), submission.annotatorId(),
                    submission.submittedAt(), submission.guideVersion(), submission.content(),
                    submission.status(), submission.returnReason()));
            return id;
        }

        @Override
        public List<Submission> findSubmissions(String taskId, String documentId, RoundType round, String annotatorId) {
            return submissions.stream()
                    .filter(s -> s.taskId().equals(taskId)
                            && s.documentId().equals(documentId)
                            && s.round() == round
                            && (annotatorId == null || s.annotatorId().equals(annotatorId)))
                    .toList();
        }

        @Override
        public Optional<Submission> findSubmissionByRequest(String annotatorId, String requestId) {
            return Optional.empty();
        }

        @Override
        public List<Submission> findSubmissionsByRound(String roundId, String annotatorId) {
            lastSubmissionRoundId = roundId;
            return submissions.stream()
                    .filter(s -> s.roundId().equals(roundId)
                            && (annotatorId == null || s.annotatorId().equals(annotatorId)))
                    .toList();
        }

        @Override
        public void updateSubmissionStatus(String submissionId, SubmissionStatus status,
                                           String returnReason, String auditNote) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeIdentityRule implements IdentityRule {
        private boolean enabled = true;
        private final Set<IdentityType> roles = new HashSet<>(Set.of(IdentityType.ANNOTATOR));

        @Override
        public boolean hasRole(Account account, IdentityType identity) {
            return roles.contains(identity);
        }

        @Override
        public DataScope resolveScope(LoginUser user, String taskId, String classId) {
            return DataScope.OWN_TASKS;
        }

        @Override
        public boolean isEnabled(Account account) {
            return enabled;
        }

        @Override
        public List<IdentityOption> availableIdentities(Account account) {
            return List.of();
        }
    }

    private static final class FakeTaskRule implements TaskRule {
        private boolean canSubmit = true;
        private TaskStatus nextStatus = TaskStatus.CUTTING_PENDING;

        @Override
        public String recognizeDocumentType(String selectedType, byte[] file) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TextRange locateReasoning(String text, String documentType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public com.seii.legal.data.entity.CaseInfo parseCaseInfo(String text, String documentType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> checkCaseInfo(String documentType, com.seii.legal.data.entity.CaseInfo info) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> checkPublish(AnnotationTask draft) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskStatus nextStatus(TaskStatus current, TaskAction action) {
            return nextStatus;
        }

        @Override
        public TaskProgress progress(String taskId, List<Submission> submissions) {
            return new TaskProgress(1, 1, 0, 0, 0);
        }

        @Override
        public boolean canSubmit(LocalDateTime deadline, LocalDateTime now) {
            return canSubmit;
        }

        @Override
        public boolean hasEnoughAnnotators(List<String> annotatorIds) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean hasSingleArbiter(String arbiterId) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeSegmentationRule implements SegmentationRule {
        private List<Integer> uncut = List.of();
        private List<Integer> lastCutPoints;
        private String lastText;

        @Override
        public List<Integer> cutPoints(String text, String guideVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> numberParagraphs(List<Integer> cutPoints, String text) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Integer> renumber(List<Integer> cutPoints, CutOperation operation) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Integer> findUncut(List<Integer> cutPoints, String text) {
            lastCutPoints = cutPoints;
            lastText = text;
            return uncut;
        }

        @Override
        public Agreement compareCut(List<Integer> cutA, List<Integer> cutB) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeElementRule implements ElementRule {
        private List<String> unassigned = List.of();

        @Override
        public String classifyNonProposition(String paragraph, String guideVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String classifyProposition(String paragraph, String guideVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String classifyPropositionSubType(String paragraph, String propositionType, String guideVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isPropositionCandidate(Element element) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> findUnassigned(List<Element> elements) {
            return unassigned;
        }

        @Override
        public Agreement compareElements(List<Element> a, List<Element> b) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeRelationRule implements RelationRule {
        private List<String> isolated = List.of();
        private List<String> lastPropositionIds;

        @Override
        public String classify(Proposition a, Proposition b, String guideVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String nextStep(List<Relation> existing) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> sortComposite(List<String> propositionIds) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String matchDirection(Proposition individual, Proposition general) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String attackDirection(Proposition attacker, Proposition target) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isSame(Proposition a, Proposition b) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isValidNesting(String expression) {
            return true;
        }

        @Override
        public List<String> findIsolated(List<Relation> relations, List<String> propositionIds) {
            lastPropositionIds = propositionIds;
            return isolated;
        }

        @Override
        public Agreement compareRelations(List<Relation> a, List<Relation> b) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeDiagramRule implements DiagramRule {
        private List<String> errors = List.of();
        private Diagram lastDiagram;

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
        public List<String> checkConsistency(Diagram diagram, List<Relation> relations) {
            lastDiagram = diagram;
            return errors;
        }

        @Override
        public Agreement compareDiagrams(Diagram a, Diagram b) {
            throw new UnsupportedOperationException();
        }
    }
}
