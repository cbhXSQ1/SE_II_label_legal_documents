package com.seii.legal.function.service;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountChangeLog;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Draft;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.ReadingRecord;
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
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.task.AnnotatorProgress;
import com.seii.legal.function.dto.task.CreateTaskCommand;
import com.seii.legal.function.dto.task.ReopenTaskCommand;
import com.seii.legal.function.dto.task.TaskDetailView;
import com.seii.legal.function.dto.task.TaskDocumentView;
import com.seii.legal.function.dto.task.TaskIdView;
import com.seii.legal.function.dto.task.TaskListItem;
import com.seii.legal.function.dto.task.TaskListView;
import com.seii.legal.function.dto.task.TaskProgressView;
import com.seii.legal.function.dto.task.UpdateTaskCommand;
import com.seii.legal.function.dto.task.WithdrawTaskCommand;
import com.seii.legal.function.event.DomainNotificationEvent;
import com.seii.legal.function.support.AdminTaskQueryStrategy;
import com.seii.legal.function.support.AnnotatorTaskQueryStrategy;
import com.seii.legal.function.support.ArbiterTaskQueryStrategy;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.DocumentUsagePolicy;
import com.seii.legal.function.support.ManagerTaskQueryStrategy;
import com.seii.legal.function.support.RoundPolicy;
import com.seii.legal.function.support.TaskDocumentAdapter;
import com.seii.legal.function.support.TaskQueryDispatcher;
import com.seii.legal.function.support.TaskStateResolver;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.task.TaskRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskAppServiceTest {

    private final FakeSessionRepository sessions = new FakeSessionRepository();
    private final FakeAccountRepository accounts = new FakeAccountRepository(List.of(
            account("mgr", "manager", "李管理", IdentityType.TASK_MANAGER),
            account("a1", "annot1", "张标注", IdentityType.ANNOTATOR),
            account("a2", "annot2", "王标注", IdentityType.ANNOTATOR),
            account("liu", "liu", "刘标注", IdentityType.ANNOTATOR),
            account("chen", "chen", "陈标注", IdentityType.ANNOTATOR),
            account("arb", "arbiter", "赵仲裁", IdentityType.ARBITER),
            account("arb2", "arbiter2", "孙复核", IdentityType.ARBITER),
            account("arb3", "arbiter3", "周仲裁", IdentityType.ARBITER),
            account("tea", "teacher", "李老师", IdentityType.TEACHER),
            account("root", "admin", "钱管理", IdentityType.ADMIN)));
    private final FakeIdentityRule identities = new FakeIdentityRule();
    private final FakeTaskRepository tasks = new FakeTaskRepository();
    private final FakeAnnotationRepository annotations = new FakeAnnotationRepository();
    private final FakeGuideRepository guides = new FakeGuideRepository();
    private final FakeDocumentRepository documents = new FakeDocumentRepository();
    private final FakeTaskRule rules = new FakeTaskRule();
    private final RoundPolicy roundPolicy = new RoundPolicy();
    private final TaskLifecycleService lifecycle = new TaskLifecycleService(tasks, roundPolicy);
    private final TaskQueryDispatcher dispatcher = new TaskQueryDispatcher(List.of(
            new ManagerTaskQueryStrategy(tasks),
            new AnnotatorTaskQueryStrategy(tasks),
            new ArbiterTaskQueryStrategy(tasks),
            new AdminTaskQueryStrategy(tasks)));
    private final AuthActionTemplate authTemplate =
            new AuthActionTemplate(sessions, accounts, identities);
    private final com.seii.legal.data.repository.AdjudicationRepository adjudications =
            org.mockito.Mockito.mock(com.seii.legal.data.repository.AdjudicationRepository.class);
    private final TaskStateResolver stateResolver =
            new TaskStateResolver(tasks, annotations, adjudications, roundPolicy);
    private final List<DomainNotificationEvent> events = new ArrayList<>();
    private final TaskAppService service = new TaskAppService(
            authTemplate, accounts, identities, tasks, annotations, guides, rules,
            new TaskDocumentAdapter(), dispatcher, documents, roundPolicy, lifecycle,
            event -> events.add((DomainNotificationEvent) event), null,
            new DocumentUsagePolicy(documents), stateResolver);

    TaskAppServiceTest() {
        documents.put(new Document("d1", "借款合同判决书", "（2026）京0101民初1号",
                "原始判决书", "", null, "mgr", null, null, SystemType.ANNOTATION, null, null));
        documents.put(new Document("d2", "买卖合同判决书", "（2026）京0101民初2号",
                "原始判决书", "", null, "mgr", null, null, SystemType.ANNOTATION, null, null));
        sessions.saved.put("cred-mgr", new LoginUser("mgr", SystemType.ANNOTATION,
                IdentityType.TASK_MANAGER, "cred-mgr", LocalDateTime.now().plusHours(1)));
        sessions.saved.put("cred-a1", new LoginUser("a1", SystemType.ANNOTATION,
                IdentityType.ANNOTATOR, "cred-a1", LocalDateTime.now().plusHours(1)));
        sessions.saved.put("cred-liu", new LoginUser("liu", SystemType.ANNOTATION,
                IdentityType.ANNOTATOR, "cred-liu", LocalDateTime.now().plusHours(1)));
        sessions.saved.put("cred-chen", new LoginUser("chen", SystemType.ANNOTATION,
                IdentityType.ANNOTATOR, "cred-chen", LocalDateTime.now().plusHours(1)));
        sessions.saved.put("cred-arb", new LoginUser("arb", SystemType.ANNOTATION,
                IdentityType.ARBITER, "cred-arb", LocalDateTime.now().plusHours(1)));
        sessions.saved.put("cred-arb2", new LoginUser("arb2", SystemType.ANNOTATION,
                IdentityType.ARBITER, "cred-arb2", LocalDateTime.now().plusHours(1)));
        sessions.saved.put("cred-arb3", new LoginUser("arb3", SystemType.ANNOTATION,
                IdentityType.ARBITER, "cred-arb3", LocalDateTime.now().plusHours(1)));
        sessions.saved.put("cred-tea", new LoginUser("tea", SystemType.TEACHING,
                IdentityType.TEACHER, "cred-tea", LocalDateTime.now().plusHours(1)));
        sessions.saved.put("cred-root", new LoginUser("root", SystemType.ANNOTATION,
                IdentityType.ADMIN, "cred-root", LocalDateTime.now().plusHours(1)));
        sessions.saved.put("cred-noid", new LoginUser("mgr", SystemType.ANNOTATION,
                null, "cred-noid", LocalDateTime.now().plusHours(1)));
    }

    @Test
    void createSavesTaskAssignmentGuideReferenceAndFirstRound() {
        AppResult<TaskIdView> result = service.create("cred-mgr", createCommand(true));

        assertTrue(result.success());
        String taskId = result.data().taskId();
        AnnotationTask saved = tasks.tasks.get(taskId);
        assertNotNull(saved);
        assertEquals("合同标注", saved.name());
        assertEquals(SystemType.ANNOTATION, saved.system());
        assertEquals(TaskStatus.DRAFT, saved.status());
        assertEquals(List.of("d1"), saved.documentIds());
        assertEquals(List.of("a1", "a2"), saved.annotatorIds());
        assertEquals("arb", saved.arbiterId());
        assertEquals("mgr", saved.publisherId());
        assertTrue(saved.draftAllowed());

        assertEquals("arb", tasks.assignments.get(taskId).arbiterId());
        assertEquals(List.of("a1", "a2"), tasks.assignments.get(taskId).annotatorIds());
        assertEquals("v1.2", guides.references.get("TASK|" + taskId));

        assertEquals(List.of("发布任务", "修改任务", "撤回任务"), result.allowedActions());

        assertEquals(1, tasks.rounds.size());
        TaskRound round = tasks.rounds.values().iterator().next();
        assertEquals(taskId, round.taskId());
        assertEquals("d1", round.documentId());
        assertEquals(RoundType.CUTTING, round.type());
        assertEquals(1, round.sequence());
        assertEquals("OPEN", round.status());
        assertNotNull(round.openedAt());
    }

    @Test
    void createWithoutDraftPublishesTask() {
        AppResult<TaskIdView> result = service.create("cred-mgr", createCommand(false));

        assertTrue(result.success());
        AnnotationTask saved = tasks.tasks.get(result.data().taskId());
        assertEquals(TaskStatus.PUBLISHED, saved.status());
        assertEquals(TaskRule.TaskAction.PUBLISH, rules.lastAction);
        assertNotNull(saved.publishedAt());
        assertEquals(List.of("修改任务", "查看进度", "撤回任务"), result.allowedActions());
    }

    @Test
    void createRejectsInsufficientAnnotators() {
        AppResult<TaskIdView> result = service.create("cred-mgr", new CreateTaskCommand(
                "合同标注", "说明", "2030-01-01 10:00:00", "v1.2", "d1",
                List.of("a1"), "arb", true));

        assertFalse(result.success());
        assertEquals("至少需要两名标注员", result.message());
        assertTrue(tasks.tasks.isEmpty());
    }

    @Test
    void createRejectsMissingArbiter() {
        AppResult<TaskIdView> result = service.create("cred-mgr", new CreateTaskCommand(
                "合同标注", "说明", "2030-01-01 10:00:00", "v1.2", "d1",
                List.of("a1", "a2"), "", true));

        assertFalse(result.success());
        assertEquals("请选择一名仲裁员", result.message());
        assertTrue(tasks.tasks.isEmpty());
    }

    @Test
    void createRejectsWhenPublishCheckReportsMissingFields() {
        rules.missing = List.of("指南版本", "文书");

        AppResult<TaskIdView> result = service.create("cred-mgr", createCommand(true));

        assertFalse(result.success());
        assertTrue(result.message().contains("指南版本"));
        assertTrue(result.message().contains("文书"));
        assertTrue(tasks.tasks.isEmpty());
    }

    @Test
    void publishMovesDraftToPublished() {
        tasks.put(task("t1", TaskStatus.DRAFT));

        AppResult<Void> result = service.publish("cred-mgr", "t1");

        assertTrue(result.success());
        assertEquals(TaskStatus.PUBLISHED, tasks.tasks.get("t1").status());
        assertEquals(TaskStatus.DRAFT, rules.lastCurrent);
        assertEquals(TaskRule.TaskAction.PUBLISH, rules.lastAction);
        assertEquals(TaskStatus.PUBLISHED, tasks.lastStatusUpdate);
        assertNotNull(tasks.tasks.get("t1").publishedAt());
        assertEquals(List.of("修改任务", "查看进度", "撤回任务"), result.allowedActions());
    }

    @Test
    void publishRejectsNonManager() {
        tasks.put(task("t1", TaskStatus.DRAFT));

        AppResult<Void> result = service.publish("cred-a1", "t1");

        assertFalse(result.success());
        assertEquals("只有任务管理者可以执行该操作", result.message());
        assertEquals(TaskStatus.DRAFT, tasks.tasks.get("t1").status());
    }

    @Test
    void updateChangesFieldsAndAssignment() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<Void> result = service.update("cred-mgr", "t1", new UpdateTaskCommand(
                "新说明", "2031-05-01 09:00:00", List.of("a1", "a2", "liu"), "arb"));

        assertTrue(result.success());
        AnnotationTask updated = tasks.tasks.get("t1");
        assertEquals("新说明", updated.description());
        assertEquals(LocalDateTime.of(2031, 5, 1, 9, 0, 0), updated.deadline());
        assertEquals(List.of("a1", "a2", "liu"), updated.annotatorIds());
        assertEquals("arb", updated.arbiterId());
        assertEquals(List.of("a1", "a2", "liu"), tasks.assignments.get("t1").annotatorIds());
        assertEquals("arb", tasks.assignments.get("t1").arbiterId());
        assertEquals(TaskRule.TaskAction.UPDATE, rules.lastAction);
        assertEquals(List.of("修改任务", "查看进度", "撤回任务"), result.allowedActions());
    }

    @Test
    void updateChangesTaskName() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<Void> result = service.update("cred-mgr", "t1", new UpdateTaskCommand(
                "改名后的任务", "新说明", null, null, null, null, null, null));

        assertTrue(result.success());
        assertEquals("改名后的任务", tasks.tasks.get("t1").name());
        assertEquals("新说明", tasks.tasks.get("t1").description());
    }

    @Test
    void updateRejectsBlankName() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<Void> result = service.update("cred-mgr", "t1", new UpdateTaskCommand(
                "  ", null, null, null, null, null, null, null));

        assertFalse(result.success());
        assertEquals("任务名称不能为空", result.message());
        assertEquals("合同标注", tasks.tasks.get("t1").name());
    }

    @Test
    void updateRejectsPastDeadline() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<Void> result = service.update("cred-mgr", "t1", new UpdateTaskCommand(
                null, null, "2020-01-01 10:00:00", null, null, null, null, null));

        assertFalse(result.success());
        assertEquals("截止时间不能早于当前时间", result.message());
    }

    @Test
    void updateRejectsBlankDeadline() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<Void> result = service.update("cred-mgr", "t1", new UpdateTaskCommand(
                null, null, " ", null, null, null, null, null));

        assertFalse(result.success());
        assertEquals("缺少：截止时间", result.message());
    }

    @Test
    void createRejectsPastDeadline() {
        AppResult<TaskIdView> result = service.create("cred-mgr", new CreateTaskCommand(
                "合同标注", "说明", "2020-01-01 10:00:00", "v1.2", "d1",
                List.of("a1", "a2"), "arb", false));

        assertFalse(result.success());
        assertEquals("截止时间不能早于当前时间", result.message());
        assertTrue(tasks.tasks.isEmpty());
    }

    @Test
    void createDirectStructuredDraftStartsWithStructuredRound() {
        AppResult<TaskIdView> result = service.create("cred-mgr", createCommand(true,
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, true)));

        assertTrue(result.success());
        AnnotationTask saved = tasks.tasks.get(result.data().taskId());
        assertEquals(TaskStatus.DRAFT, saved.status());
        assertEquals(TaskWorkflow.DIRECT_STRUCTURED, saved.workflow().template());
        assertFalse(saved.workflow().cuttingRequired());
        assertTrue(saved.workflow().structuredRequired());
        assertTrue(saved.workflow().diagramReviewRequired());
        assertTrue(saved.workflow().arbitrationRequired());
        assertEquals(1, tasks.rounds.size());
        TaskRound round = tasks.rounds.values().iterator().next();
        assertEquals(RoundType.STRUCTURED, round.type());
        assertEquals(1, round.sequence());
    }

    @Test
    void createDirectStructuredPublishesIntoStructuredPhase() {
        AppResult<TaskIdView> result = service.create("cred-mgr", createCommand(false,
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, true)));

        assertTrue(result.success());
        AnnotationTask saved = tasks.tasks.get(result.data().taskId());
        assertEquals(TaskStatus.CUTTING_CONFIRMED, saved.status());
        assertNotNull(saved.publishedAt());
        assertEquals(TaskRule.TaskAction.PUBLISH, rules.lastAction);
        assertEquals(List.of("查看进度", "重开本轮"), result.allowedActions());
        TaskRound round = tasks.rounds.values().iterator().next();
        assertEquals(RoundType.STRUCTURED, round.type());
    }

    @Test
    void createLightKeepsCuttingFirstRound() {
        AppResult<TaskIdView> result = service.create("cred-mgr", createCommand(true,
                TaskWorkflow.preset(TaskWorkflow.LIGHT, false)));

        assertTrue(result.success());
        AnnotationTask saved = tasks.tasks.get(result.data().taskId());
        assertEquals(TaskStatus.DRAFT, saved.status());
        assertEquals(TaskWorkflow.LIGHT, saved.workflow().template());
        assertTrue(saved.workflow().cuttingRequired());
        assertTrue(saved.workflow().structuredRequired());
        assertFalse(saved.workflow().diagramReviewRequired());
        assertFalse(saved.workflow().arbitrationRequired());
        TaskRound round = tasks.rounds.values().iterator().next();
        assertEquals(RoundType.CUTTING, round.type());
    }

    @Test
    void createAllowsSingleAnnotatorWithoutArbitration() {
        AppResult<TaskIdView> result = service.create("cred-mgr", new CreateTaskCommand(
                "合同标注", "说明", "2030-01-01 10:00:00", "v1.2", "d1",
                List.of("a1"), "arb", false,
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, false)));

        assertTrue(result.success());
        AnnotationTask saved = tasks.tasks.get(result.data().taskId());
        assertEquals(List.of("a1"), saved.annotatorIds());
        assertFalse(saved.workflow().arbitrationRequired());
        assertEquals(TaskStatus.CUTTING_CONFIRMED, saved.status());
    }

    @Test
    void createRejectsSingleAnnotatorWhenArbitrationRequired() {
        AppResult<TaskIdView> result = service.create("cred-mgr", new CreateTaskCommand(
                "合同标注", "说明", "2030-01-01 10:00:00", "v1.2", "d1",
                List.of("a1"), "arb", true,
                TaskWorkflow.preset(TaskWorkflow.LIGHT, true)));

        assertFalse(result.success());
        assertEquals("至少需要两名标注员", result.message());
        assertTrue(tasks.tasks.isEmpty());
    }

    @Test
    void publishDirectStructuredDraftEntersStructuredPhase() {
        tasks.put(task("t1", TaskStatus.DRAFT,
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, true)));

        AppResult<Void> result = service.publish("cred-mgr", "t1");

        assertTrue(result.success());
        assertEquals(TaskStatus.CUTTING_CONFIRMED, tasks.tasks.get("t1").status());
        assertEquals(TaskStatus.CUTTING_CONFIRMED, tasks.lastStatusUpdate);
        assertNotNull(tasks.tasks.get("t1").publishedAt());
        assertEquals(List.of("查看进度", "重开本轮"), result.allowedActions());
    }

    @Test
    void publishRejectsSingleAnnotatorWhenArbitrationRequired() {
        tasks.put(task("t1", TaskStatus.DRAFT,
                TaskWorkflow.preset(TaskWorkflow.LIGHT, true), List.of("a1")));

        AppResult<Void> result = service.publish("cred-mgr", "t1");

        assertFalse(result.success());
        assertEquals("缺少：标注员", result.message());
        assertEquals(TaskStatus.DRAFT, tasks.tasks.get("t1").status());
    }

    @Test
    void publishAllowsSingleAnnotatorWithoutArbitration() {
        tasks.put(task("t1", TaskStatus.DRAFT,
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, false), List.of("a1")));

        AppResult<Void> result = service.publish("cred-mgr", "t1");

        assertTrue(result.success());
        assertEquals(TaskStatus.CUTTING_CONFIRMED, tasks.tasks.get("t1").status());
    }

    @Test
    void detailAndListExposeWorkflow() {
        TaskWorkflow workflow = TaskWorkflow.preset(TaskWorkflow.LIGHT, false);
        tasks.put(task("t1", TaskStatus.PUBLISHED, workflow));

        AppResult<TaskDetailView> detail = service.detail("cred-mgr", "t1");
        assertTrue(detail.success());
        assertEquals(workflow, detail.data().workflow());

        AppResult<TaskListView> list = service.myTasks("cred-mgr", SystemType.ANNOTATION, 1, 20);
        assertTrue(list.success());
        assertEquals(workflow, list.data().tasks().get(0).workflow());
    }

    @Test
    void updateKeepsWorkflowAfterPublish() {
        TaskWorkflow workflow = TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, true);
        tasks.put(task("t1", TaskStatus.PUBLISHED, workflow));

        AppResult<Void> result = service.update("cred-mgr", "t1", new UpdateTaskCommand(
                null, null, null, null, null, null, null, null,
                TaskWorkflow.preset(TaskWorkflow.LIGHT, false)));

        assertTrue(result.success());
        assertEquals(workflow, tasks.tasks.get("t1").workflow());
    }

    @Test
    void draftUpdateCanChangeWorkflowAndFirstRound() {
        tasks.put(task("t1", TaskStatus.DRAFT, TaskWorkflow.full()));
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "OPEN",
                LocalDateTime.of(2026, 9, 1, 9, 0), null));

        AppResult<Void> result = service.update("cred-mgr", "t1", new UpdateTaskCommand(
                null, null, null, null, null, null, null, null,
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, false)));

        assertTrue(result.success());
        AnnotationTask saved = tasks.tasks.get("t1");
        assertEquals(TaskWorkflow.DIRECT_STRUCTURED, saved.workflow().template());
        assertFalse(saved.workflow().arbitrationRequired());
        assertTrue(tasks.closedRounds.contains("r1"));
        TaskRound current = tasks.findCurrentRound("t1", "d1", RoundType.STRUCTURED).orElseThrow();
        assertEquals(1, current.sequence());
    }

    @Test
    void legacyTaskWithoutWorkflowDefaultsToFull() {
        AnnotationTask legacy = new AnnotationTask("t1", SystemType.ANNOTATION, "合同标注", "说明",
                LocalDateTime.of(2030, 1, 1, 10, 0), "v1.2", List.of("d1"),
                List.of("a1", "a2"), "arb", TaskStatus.DRAFT, true, "mgr", null, null);

        assertEquals(TaskWorkflow.full(), legacy.workflow());
    }

    @Test
    void myTasksReturnsPaginationMetadata() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));
        tasks.put(new AnnotationTask("t2", SystemType.ANNOTATION, "其他任务", "", null, "v1.2",
                List.of("d2"), List.of("a1"), "arb", TaskStatus.DRAFT, true, "mgr", null, null));

        AppResult<TaskListView> result = service.myTasks("cred-mgr", SystemType.ANNOTATION, "其他", 1, 10);

        assertTrue(result.success());
        assertEquals(1, result.data().total());
        assertEquals(1, result.data().page());
        assertEquals(10, result.data().size());
        assertEquals("t2", result.data().tasks().get(0).id());
    }

    @Test
    void updateRejectsConfirmedTask() {
        tasks.put(task("t1", TaskStatus.CONFIRMED));

        AppResult<Void> result = service.update("cred-mgr", "t1", new UpdateTaskCommand("x", null, null, null));

        assertFalse(result.success());
        assertEquals("任务已确认", result.message());
    }

    @Test
    void withdrawStoresReasonAndStatus() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<Void> result = service.withdraw("cred-mgr", "t1", new WithdrawTaskCommand("重复任务"));

        assertTrue(result.success());
        assertEquals(TaskStatus.WITHDRAWN, tasks.tasks.get("t1").status());
        assertEquals("重复任务", tasks.tasks.get("t1").withdrawReason());
        assertEquals(TaskRule.TaskAction.WITHDRAW, rules.lastAction);
        assertEquals(List.of("重新发布", "修改任务", "删除任务", "查看撤回原因"),
                result.allowedActions());
    }

    @Test
    void withdrawRejectsConfirmedTask() {
        tasks.put(task("t1", TaskStatus.CONFIRMED));

        AppResult<Void> result = service.withdraw("cred-mgr", "t1", new WithdrawTaskCommand("撤销"));

        assertFalse(result.success());
        assertEquals("任务已确认", result.message());
        assertEquals(TaskStatus.CONFIRMED, tasks.tasks.get("t1").status());
    }

    @Test
    void reopenClosesOldRoundAndOpensNextRound() {
        tasks.put(task("t1", TaskStatus.CUTTING_PENDING));
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "LOCKED",
                LocalDateTime.of(2026, 1, 1, 9, 0), null));

        AppResult<Void> result = service.reopen("cred-mgr", "t1", new ReopenTaskCommand(1, "重新标注"));

        assertTrue(result.success());
        assertEquals(TaskStatus.REOPENED, tasks.tasks.get("t1").status());
        assertTrue(tasks.closedRounds.contains("r1"));
        assertNotNull(tasks.rounds.get("r1").closedAt());
        assertEquals(2, tasks.rounds.size());
        TaskRound reopened = tasks.rounds.values().stream()
                .filter(r -> !r.roundId().equals("r1"))
                .findFirst().orElseThrow();
        assertEquals(RoundType.CUTTING, reopened.type());
        assertEquals(2, reopened.sequence());
        assertEquals(task("t1", TaskStatus.REOPENED).taskId(), reopened.taskId());
        assertEquals(TaskRule.TaskAction.REOPEN, rules.lastAction);
        assertEquals(List.of("查看进度"), result.allowedActions());
    }

    @Test
    void reopenRejectsConfirmedTask() {
        tasks.put(task("t1", TaskStatus.CONFIRMED));

        AppResult<Void> result = service.reopen("cred-mgr", "t1", new ReopenTaskCommand(1, "重开"));

        assertFalse(result.success());
        assertEquals("任务已确认", result.message());
    }

    @Test
    void myTasksDispatchesByManagerIdentity() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));
        tasks.put(new AnnotationTask("t2", SystemType.ANNOTATION, "他人任务", "", null, "v1",
                List.of("d2"), List.of("a1"), "arb", TaskStatus.DRAFT, true, "other", null, null));

        AppResult<TaskListView> result = service.myTasks("cred-mgr", SystemType.ANNOTATION, 1, 20);

        assertTrue(result.success());
        assertEquals(1, result.data().tasks().size());
        assertEquals("t1", result.data().tasks().get(0).id());
        assertEquals("v1.2", result.data().tasks().get(0).guide());
        assertEquals(List.of("张标注", "王标注"), result.data().tasks().get(0).annotators());
        assertEquals("赵仲裁", result.data().tasks().get(0).arbiter());
        assertTrue(tasks.managerQueried);
        assertFalse(tasks.annotatorQueried);
    }

    @Test
    void myTasksDispatchesByAnnotatorIdentity() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<TaskListView> result = service.myTasks("cred-a1", SystemType.ANNOTATION, 1, 20);

        assertTrue(result.success());
        assertEquals(1, result.data().tasks().size());
        assertTrue(tasks.annotatorQueried);
    }

    @Test
    void myTasksDispatchesAdminToSystemWideQuery() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<TaskListView> result = service.myTasks("cred-root", SystemType.ANNOTATION, 1, 20);

        assertTrue(result.success());
        assertEquals(1, result.data().tasks().size());
        assertTrue(tasks.findAllQueried);
        assertEquals(SystemType.ANNOTATION, tasks.lastFindAllSystem);
    }

    @Test
    void myTasksRejectsSessionWithoutIdentity() {
        AppResult<TaskListView> result = service.myTasks("cred-noid", SystemType.ANNOTATION, 1, 20);

        assertFalse(result.success());
        assertEquals("没有可进入的身份，请重新选择", result.message());
    }

    @Test
    void detailMapsDocumentAndAssignment() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));
        tasks.assignments.put("t1", new TaskAssignment("t1", List.of("a1", "a2"), "arb",
                LocalDateTime.of(2026, 1, 1, 9, 0)));

        AppResult<TaskDetailView> result = service.detail("cred-arb", "t1");

        assertTrue(result.success());
        TaskDetailView view = result.data();
        assertEquals("t1", view.id());
        assertEquals("合同标注", view.name());
        assertEquals("d1", view.documentId());
        assertEquals(List.of("张标注", "王标注"), view.annotators());
        assertEquals("赵仲裁", view.arbiter());
        assertEquals(TaskStatus.PUBLISHED, view.status());
        assertEquals("李管理", view.publisher());
        assertEquals("2030-01-01 10:00:00", view.deadline());
        assertEquals(List.of("查看进度"), result.allowedActions());
    }

    @Test
    void detailRejectsUnrelatedAnnotator() {
        tasks.put(new AnnotationTask("t1", SystemType.ANNOTATION, "合同标注", "说明",
                LocalDateTime.of(2030, 1, 1, 10, 0), "v1.2", List.of("d1"),
                List.of("a2"), "arb", TaskStatus.PUBLISHED, true, "mgr", null, null));

        AppResult<TaskDetailView> result = service.detail("cred-a1", "t1");

        assertFalse(result.success());
        assertEquals("无权查看该任务", result.message());
    }

    @Test
    void detailRejectsMissingTask() {
        AppResult<TaskDetailView> result = service.detail("cred-mgr", "missing");

        assertFalse(result.success());
        assertEquals("任务不存在", result.message());
    }

    @Test
    void progressUsesRepositoryProgressAndSubmissions() {
        tasks.put(task("t1", TaskStatus.STRUCTURED_PENDING));
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "OPEN",
                LocalDateTime.of(2026, 9, 1, 9, 0), null));
        tasks.progress = new TaskProgress(2, 1, 1, 3, 0);
        tasks.assignments.put("t1", new TaskAssignment("t1", List.of("a1", "a2"), "arb",
                LocalDateTime.of(2026, 1, 1, 9, 0)));
        LocalDateTime submittedAt = LocalDateTime.of(2026, 9, 28, 14, 20, 0);
        annotations.submissions.add(new Submission("s1", "t1", "d1", RoundType.CUTTING, "r1",
                "a1", submittedAt, "v1.2", "{}", SubmissionStatus.SUBMITTED, null));

        AppResult<TaskProgressView> result = service.progress("cred-mgr", "t1");

        assertTrue(result.success());
        TaskProgressView view = result.data();
        assertEquals(2, view.due());
        assertEquals(1, view.submitted());
        assertEquals(1, view.unsubmitted());
        assertEquals(3, view.conflictCount());
        assertEquals(0, view.confirmedCount());
        assertEquals(2, view.annotators().size());
        assertEquals("r1", annotations.lastQueriedRoundId);
        AnnotatorProgress first = view.annotators().get(0);
        assertEquals("a1", first.id());
        assertEquals("张标注", first.name());
        assertEquals("已提交", first.status());
        assertEquals("2026-09-28 14:20:00", first.submittedAt());
        AnnotatorProgress second = view.annotators().get(1);
        assertEquals("a2", second.id());
        assertEquals("未提交", second.status());
        assertEquals("", second.submittedAt());
        assertEquals(List.of("查看进度", "重开本轮"), result.allowedActions());
    }

    @Test
    void progressFallsBackToAnnotatorIdsWhenRepositoryProgressMissing() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));
        tasks.progress = null;
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "OPEN",
                LocalDateTime.of(2026, 9, 1, 9, 0), null));
        annotations.submissions.add(new Submission("s1", "t1", "d1", RoundType.CUTTING, "r1",
                "a1", LocalDateTime.of(2026, 9, 28, 14, 20, 0), "v1.2", "{}",
                SubmissionStatus.SUBMITTED, null));

        AppResult<TaskProgressView> result = service.progress("cred-mgr", "t1");

        assertTrue(result.success());
        TaskProgressView view = result.data();
        assertEquals(2, view.due());
        assertEquals(1, view.submitted());
        assertEquals(1, view.unsubmitted());
        assertEquals(0, view.conflictCount());
        assertEquals(0, view.confirmedCount());
        assertEquals(2, view.annotators().size());
        assertEquals("2026-09-28 14:20:00", view.annotators().get(0).submittedAt());
        assertEquals("", view.annotators().get(1).submittedAt());
        assertEquals(List.of("修改任务", "查看进度", "撤回任务"), result.allowedActions());
    }

    @Test
    void progressRejectsUnsupportedIdentity() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<TaskProgressView> result = service.progress("cred-tea", "t1");

        assertFalse(result.success());
        assertEquals("当前身份不能查看任务进度", result.message());
    }

    @Test
    void progressAllowsInvolvedAnnotatorAndRejectsUnrelatedOne() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<TaskProgressView> involved = service.progress("cred-a1", "t1");
        assertTrue(involved.success());

        tasks.put(new AnnotationTask("t1", SystemType.ANNOTATION, "合同标注", "说明",
                LocalDateTime.of(2030, 1, 1, 10, 0), "v1.2", List.of("d1"),
                List.of("a2"), "arb", TaskStatus.PUBLISHED, true, "mgr", null, null));
        AppResult<TaskProgressView> unrelated = service.progress("cred-a1", "t1");
        assertFalse(unrelated.success());
        assertEquals("无权查看该任务", unrelated.message());
    }

    @Test
    void myTasksHidesDraftFromAnnotatorButNotManager() {
        tasks.put(task("t1", TaskStatus.DRAFT));

        AppResult<TaskListView> annotator = service.myTasks("cred-a1", SystemType.ANNOTATION, 1, 20);
        assertTrue(annotator.success());
        assertTrue(annotator.data().tasks().isEmpty());

        AppResult<TaskListView> manager = service.myTasks("cred-mgr", SystemType.ANNOTATION, 1, 20);
        assertTrue(manager.success());
        assertEquals(1, manager.data().tasks().size());
    }

    @Test
    void rejectsDisabledAccount() {
        identities.enabled = false;

        AppResult<TaskListView> result = service.myTasks("cred-mgr", SystemType.ANNOTATION, 1, 20);

        assertFalse(result.success());
        assertEquals("账号已停用，请联系管理员", result.message());
    }

    @Test
    void missingCredentialThrowsSessionExpired() {
        AuthException error = assertThrows(AuthException.class,
                () -> service.detail("no-such-cred", "t1"));

        assertEquals("登录已失效，请重新登录", error.getMessage());
    }

    @Test
    void createRejectsMultipleDocumentsForNormalTask() {
        AppResult<TaskIdView> result = service.create("cred-mgr", new CreateTaskCommand(
                "多文书任务", "说明", "2030-01-01 10:00:00", "v1.2", null,
                List.of("a1", "a2"), "arb", true, TaskWorkflow.full(),
                List.of("d1", "d2")));

        assertFalse(result.success());
        assertEquals("普通标注任务只能包含一份文书", result.message());
        assertTrue(tasks.rounds.isEmpty());
    }

    @Test
    void createStillAcceptsLegacyDocumentId() {
        AppResult<TaskIdView> result = service.create("cred-mgr", createCommand(true));

        assertTrue(result.success());
        assertEquals(List.of("d1"), tasks.tasks.get(result.data().taskId()).documentIds());
        assertEquals(1, tasks.rounds.size());
    }

    @Test
    void deleteRemovesDraftTask() {
        tasks.put(task("t1", TaskStatus.DRAFT));
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "OPEN",
                LocalDateTime.of(2026, 9, 1, 9, 0), null));

        AppResult<Void> result = service.delete("cred-mgr", "t1");

        assertTrue(result.success());
        assertFalse(tasks.tasks.containsKey("t1"));
        assertTrue(tasks.rounds.isEmpty());
    }

    @Test
    void deleteRejectsPublishedTask() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<Void> result = service.delete("cred-mgr", "t1");

        assertFalse(result.success());
        assertEquals("只有草稿或已撤回任务可以删除", result.message());
        assertTrue(tasks.tasks.containsKey("t1"));
    }

    @Test
    void deleteRejectsOtherManager() {
        tasks.put(new AnnotationTask("t1", SystemType.ANNOTATION, "合同标注", "说明",
                LocalDateTime.of(2030, 1, 1, 10, 0), "v1.2", List.of("d1"),
                List.of("a1", "a2"), "arb", TaskStatus.DRAFT, true, "other", null, null));

        AppResult<Void> result = service.delete("cred-mgr", "t1");

        assertFalse(result.success());
        assertEquals("只有任务管理者可以执行该操作", result.message());
        assertTrue(tasks.tasks.containsKey("t1"));
    }

    @Test
    void deleteAllowsWithdrawnTaskWithoutSubmissions() {
        tasks.put(task("t1", TaskStatus.WITHDRAWN));
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "CLOSED",
                LocalDateTime.of(2026, 9, 1, 9, 0), LocalDateTime.of(2026, 9, 2, 9, 0)));

        AppResult<Void> result = service.delete("cred-mgr", "t1");

        assertTrue(result.success());
        assertFalse(tasks.tasks.containsKey("t1"));
    }

    @Test
    void deleteRejectsWithdrawnTaskWithSubmissions() {
        tasks.put(task("t1", TaskStatus.WITHDRAWN));
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "CLOSED",
                LocalDateTime.of(2026, 9, 1, 9, 0), LocalDateTime.of(2026, 9, 2, 9, 0)));
        annotations.submissions.add(submission("t1", "d1", "r1", "liu",
                "{}", LocalDateTime.of(2026, 9, 1, 10, 0)));

        AppResult<Void> result = service.delete("cred-mgr", "t1");

        assertFalse(result.success());
        assertTrue(result.message().contains("不能删除"));
        assertTrue(tasks.tasks.containsKey("t1"));
    }

    @Test
    void progressSeparatesAdjudicatedAndPendingConflicts() {
        tasks.put(task("t1", TaskStatus.CUTTING_PENDING));
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "OPEN",
                LocalDateTime.of(2026, 9, 1, 9, 0), null));
        tasks.progress = new TaskProgress(2, 2, 0, 1, 0);
        tasks.assignments.put("t1", new TaskAssignment("t1", List.of("a1", "a2"), "arb",
                LocalDateTime.of(2026, 1, 1, 9, 0)));
        annotations.submissions.add(new Submission("s1", "t1", "d1", RoundType.CUTTING, "r1",
                "a1", LocalDateTime.of(2026, 9, 28, 14, 20, 0), "v1.2", "{\"a\":1}",
                SubmissionStatus.SUBMITTED, null));
        annotations.submissions.add(new Submission("s2", "t1", "d1", RoundType.CUTTING, "r1",
                "a2", LocalDateTime.of(2026, 9, 28, 14, 25, 0), "v1.2", "{\"a\":2}",
                SubmissionStatus.SUBMITTED, null));

        AppResult<TaskProgressView> result = service.progress("cred-mgr", "t1");

        assertTrue(result.success());
        TaskProgressView view = result.data();
        assertEquals(1, view.adjudicatedConflicts());
        assertEquals(0, view.pendingConflicts());
        assertEquals(view.adjudicatedConflicts(), view.conflictCount());
    }

    @Test
    void progressCountsPendingConflictWhenNotAdjudicated() {
        tasks.put(task("t1", TaskStatus.CUTTING_PENDING));
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "OPEN",
                LocalDateTime.of(2026, 9, 1, 9, 0), null));
        tasks.progress = new TaskProgress(2, 2, 0, 0, 0);
        tasks.assignments.put("t1", new TaskAssignment("t1", List.of("a1", "a2"), "arb",
                LocalDateTime.of(2026, 1, 1, 9, 0)));
        annotations.submissions.add(new Submission("s1", "t1", "d1", RoundType.CUTTING, "r1",
                "a1", LocalDateTime.of(2026, 9, 28, 14, 20, 0), "v1.2", "{\"a\":1}",
                SubmissionStatus.SUBMITTED, null));
        annotations.submissions.add(new Submission("s2", "t1", "d1", RoundType.CUTTING, "r1",
                "a2", LocalDateTime.of(2026, 9, 28, 14, 25, 0), "v1.2", "{\"a\":2}",
                SubmissionStatus.SUBMITTED, null));

        AppResult<TaskProgressView> result = service.progress("cred-mgr", "t1");

        assertTrue(result.success());
        assertEquals(0, result.data().adjudicatedConflicts());
        assertEquals(1, result.data().pendingConflicts());
    }

    @Test
    void updateRejectsMultipleDocumentsForNormalTask() {
        tasks.put(task("t1", TaskStatus.DRAFT));
        tasks.rounds.put("r1", new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "OPEN",
                LocalDateTime.of(2026, 9, 1, 9, 0), null));

        AppResult<Void> result = service.update("cred-mgr", "t1", new UpdateTaskCommand(
                null, null, null, null, null, null, null, null, null,
                List.of("d1", "d2")));

        assertFalse(result.success());
        assertEquals("普通标注任务只能包含一份文书", result.message());
        assertEquals(List.of("d1"), tasks.tasks.get("t1").documentIds());
    }

    @Test
    void createRejectsMultipleDocumentsEvenWhenPublishing() {
        AppResult<TaskIdView> created = service.create("cred-mgr", new CreateTaskCommand(
                "多文书任务", "说明", "2030-01-01 10:00:00", "v1.2", null,
                List.of("a1", "a2"), "arb", true, TaskWorkflow.full(),
                List.of("d1", "d2")));

        assertFalse(created.success());
        assertEquals("普通标注任务只能包含一份文书", created.message());
        assertTrue(tasks.rounds.isEmpty());
    }

    @Test
    void withdrawThenRepublishOpensNewRoundAndIgnoresOldSubmission() {
        tasks.put(task("t1", TaskStatus.PUBLISHED, TaskWorkflow.full(), List.of("liu", "chen")));
        tasks.rounds.put("r1", openRound("r1", "t1", "d1", RoundType.CUTTING, 1));
        annotations.submissions.add(submission("t1", "d1", "r1", "liu",
                "{\"old\":1}", LocalDateTime.of(2026, 9, 28, 14, 20)));

        AppResult<Void> withdrawn = service.withdraw("cred-mgr", "t1",
                new WithdrawTaskCommand("换人重做"));
        assertTrue(withdrawn.success());
        assertEquals(TaskStatus.WITHDRAWN, tasks.tasks.get("t1").status());
        assertNotNull(tasks.rounds.get("r1").closedAt());
        assertTrue(withdrawn.allowedActions().contains("重新发布"));

        AppResult<Void> republished = service.publish("cred-mgr", "t1");
        assertTrue(republished.success());
        assertEquals(TaskStatus.PUBLISHED, tasks.tasks.get("t1").status());
        assertEquals(2, tasks.rounds.size());
        TaskRound current = tasks.findCurrentRound("t1", "d1", RoundType.CUTTING).orElseThrow();
        assertEquals(2, current.sequence());
        assertFalse(current.roundId().equals("r1"));

        // 旧提交属于已关闭轮次，不阻塞新轮。
        assertTrue(annotations.submissions.stream()
                .allMatch(item -> item.roundId().equals("r1")));
        AppResult<TaskListView> liu = service.myTasks("cred-liu", SystemType.ANNOTATION, 1, 20);
        assertTrue(liu.success());
        assertEquals("未提交", liu.data().tasks().get(0).mySubmissionStatus());
        assertEquals(2, liu.data().tasks().get(0).currentRoundSequence());
    }

    @Test
    void reopenRotatesOnlyTargetDocument() {
        tasks.put(multiDocumentTask("t1", TaskStatus.STRUCTURED_PENDING));
        tasks.rounds.put("r1", openRound("r1", "t1", "d1", RoundType.STRUCTURED, 1));
        tasks.rounds.put("r2", openRound("r2", "t1", "d2", RoundType.STRUCTURED, 1));

        AppResult<Void> result = service.reopen("cred-mgr", "t1",
                new ReopenTaskCommand(null, "只看 D1", "d1"));

        assertTrue(result.success());
        assertEquals(TaskStatus.REOPENED, tasks.tasks.get("t1").status());
        assertNotNull(tasks.rounds.get("r1").closedAt());
        assertNull(tasks.rounds.get("r2").closedAt());
        assertEquals(3, tasks.rounds.size());
        TaskRound rotated = tasks.findCurrentRound("t1", "d1", RoundType.STRUCTURED).orElseThrow();
        assertEquals(2, rotated.sequence());
        assertEquals("r2", tasks.findCurrentRound("t1", "d2", RoundType.STRUCTURED)
                .orElseThrow().roundId());
    }

    @Test
    void reopenRejectsDocumentOutsideTask() {
        tasks.put(task("t1", TaskStatus.STRUCTURED_PENDING));
        tasks.rounds.put("r1", openRound("r1", "t1", "d1", RoundType.STRUCTURED, 1));

        AppResult<Void> result = service.reopen("cred-mgr", "t1",
                new ReopenTaskCommand(null, "误传", "d9"));

        assertFalse(result.success());
        assertEquals("文书不属于该任务", result.message());
        assertNull(tasks.rounds.get("r1").closedAt());
    }

    @Test
    void listDetailAndProgressExposeUnifiedPhaseFlagsAndReturnReason() {
        tasks.put(task("t1", TaskStatus.STRUCTURED_PENDING));
        tasks.rounds.put("r1", openRound("r1", "t1", "d1", RoundType.STRUCTURED, 1));
        annotations.submissions.add(new Submission("s1", "t1", "d1", RoundType.STRUCTURED,
                "r1", "a1", LocalDateTime.of(2026, 9, 28, 14, 20), "v1.2", "{}",
                SubmissionStatus.RETURNED, "图示有误"));
        annotations.submissions.add(new Submission("s2", "t1", "d1", RoundType.STRUCTURED,
                "r1", "a2", LocalDateTime.of(2026, 9, 28, 14, 25), "v1.2", "{}",
                SubmissionStatus.SUBMITTED, null));

        AppResult<TaskListView> list = service.myTasks("cred-a1", SystemType.ANNOTATION, 1, 20);
        assertTrue(list.success());
        TaskListItem item = list.data().tasks().get(0);
        assertEquals("STRUCTURED_ANNOTATING", item.phase());
        assertEquals("标注已退回待重交", item.phaseLabel());
        assertFalse(item.reopened());
        assertTrue(item.returned());
        assertFalse(item.annotatorsSubmitted());
        assertFalse(item.roundSubmitted());
        assertFalse(item.pendingArbitration());
        assertFalse(item.pendingDiagramReview());
        assertFalse(item.pendingFinalConfirm());
        assertEquals("RETURNED", item.mySubmissionStatus());
        assertEquals("图示有误", item.myReturnReason());

        AppResult<TaskDetailView> detail = service.detail("cred-mgr", "t1");
        assertTrue(detail.success());
        assertEquals("STRUCTURED_ANNOTATING", detail.data().phase());
        assertEquals("标注已退回待重交", detail.data().phaseLabel());
        assertTrue(detail.data().returned());
        assertFalse(detail.data().annotatorsSubmitted());
        assertFalse(detail.data().pendingArbitration());

        AppResult<TaskProgressView> progress = service.progress("cred-mgr", "t1");
        assertTrue(progress.success());
        TaskProgressView view = progress.data();
        assertEquals("STRUCTURED_ANNOTATING", view.phase());
        assertEquals("标注已退回待重交", view.phaseLabel());
        assertTrue(view.returned());
        assertFalse(view.annotatorsSubmitted());
        assertFalse(view.pendingArbitration());
        AnnotatorProgress returnedProgress = view.annotators().stream()
                .filter(annotator -> "a1".equals(annotator.id())).findFirst().orElseThrow();
        assertEquals("RETURNED", returnedProgress.status());
        assertEquals("图示有误", returnedProgress.returnReason());
        AnnotatorProgress submittedProgress = view.annotators().stream()
                .filter(annotator -> "a2".equals(annotator.id())).findFirst().orElseThrow();
        assertEquals("已提交", submittedProgress.status());
        assertNull(submittedProgress.returnReason());
    }

    @Test
    void listDetailAndProgressExposePendingArbitrationWhenAllSubmitted() {
        tasks.put(task("t1", TaskStatus.CUTTING_PENDING));
        tasks.rounds.put("r1", openRound("r1", "t1", "d1", RoundType.CUTTING, 1));
        annotations.submissions.add(submission("t1", "d1", "r1", "a1", "{\"a\":1}",
                LocalDateTime.of(2026, 9, 28, 14, 20)));
        annotations.submissions.add(submission("t1", "d1", "r1", "a2", "{\"a\":2}",
                LocalDateTime.of(2026, 9, 28, 14, 25)));

        TaskDetailView detail = service.detail("cred-mgr", "t1").data();
        assertEquals("CUTTING_ARBITRATING", detail.phase());
        assertEquals("切分待裁定", detail.phaseLabel());
        assertTrue(detail.annotatorsSubmitted());
        assertFalse(detail.roundSubmitted());
        assertTrue(detail.pendingArbitration());
        assertFalse(detail.pendingDiagramReview());
        assertFalse(detail.pendingFinalConfirm());

        TaskProgressView view = service.progress("cred-mgr", "t1").data();
        assertEquals("CUTTING_ARBITRATING", view.phase());
        assertEquals("切分待裁定", view.phaseLabel());
        assertTrue(view.annotatorsSubmitted());
        assertTrue(view.pendingArbitration());

        TaskListItem item = service.myTasks("cred-a1", SystemType.ANNOTATION, 1, 20)
                .data().tasks().get(0);
        assertEquals("CUTTING_ARBITRATING", item.phase());
        assertEquals("切分待裁定", item.phaseLabel());
        assertTrue(item.pendingArbitration());
        assertEquals("已提交", item.mySubmissionStatus());
    }

    @Test
    void withdrawnTasksAreHiddenFromAnnotatorAndArbiterButVisibleToManager() {
        tasks.put(task("t1", TaskStatus.WITHDRAWN));

        AppResult<TaskListView> annotator = service.myTasks("cred-a1",
                SystemType.ANNOTATION, 1, 20);
        assertTrue(annotator.success());
        assertTrue(annotator.data().tasks().isEmpty());

        AppResult<TaskListView> arbiter = service.myTasks("cred-arb",
                SystemType.ANNOTATION, 1, 20);
        assertTrue(arbiter.success());
        assertTrue(arbiter.data().tasks().isEmpty());

        AppResult<TaskListView> manager = service.myTasks("cred-mgr",
                SystemType.ANNOTATION, 1, 20);
        assertTrue(manager.success());
        assertEquals(1, manager.data().tasks().size());
        assertEquals("WITHDRAWN", manager.data().tasks().get(0).phase());
    }

    @Test
    void publishAndReopenNotificationsCarryTaskAndDocumentLocation() {
        AppResult<TaskIdView> created = service.create("cred-mgr", createCommand(false));
        assertTrue(created.success());
        String taskId = created.data().taskId();
        DomainNotificationEvent published = events.stream()
                .filter(event -> "TASK_PUBLISHED".equals(event.type()))
                .findFirst().orElseThrow();
        assertTrue(published.content().contains("任务《合同标注》已发布，请查看当前轮次任务。"));
        assertTrue(published.content().contains(
                "定位：/task/progress?taskId=" + taskId + "&documentId=d1"));
        events.clear();

        AppResult<Void> reopened = service.reopen("cred-mgr", taskId,
                new ReopenTaskCommand(1, "重新提交"));
        assertTrue(reopened.success(), reopened.message());
        DomainNotificationEvent reopenEvent = events.stream()
                .filter(event -> "TASK_REOPENED".equals(event.type()))
                .findFirst().orElseThrow();
        assertTrue(reopenEvent.content().contains("已重开本轮，请修改后重新提交。"));
        assertTrue(reopenEvent.content().contains("重开原因：重新提交"));
        assertTrue(reopenEvent.content().contains(
                "定位：/task/progress?taskId=" + taskId + "&documentId=d1"));
    }

    @Test
    void createPersistsDistinctFinalReviewerAndNotifiesFinalReviewer() {
        CreateTaskCommand command = new CreateTaskCommand(
                "合同标注", "说明", "2030-01-01 10:00:00", "v1.2", "d1",
                List.of("a1", "a2"), "arb", false, TaskWorkflow.full(), null, "arb2");

        AppResult<TaskIdView> result = service.create("cred-mgr", command);

        assertTrue(result.success(), result.message());
        AnnotationTask saved = tasks.tasks.get(result.data().taskId());
        assertEquals("arb", saved.arbiterId());
        assertEquals("arb2", saved.finalReviewerId());
        assertEquals("arb2", saved.effectiveFinalReviewerId());
        DomainNotificationEvent published = events.stream()
                .filter(event -> "TASK_PUBLISHED".equals(event.type()))
                .findFirst().orElseThrow();
        assertTrue(published.receiverIds().contains("arb"));
        assertTrue(published.receiverIds().contains("arb2"));

        TaskDetailView detail = service.detail("cred-mgr", result.data().taskId()).data();
        assertEquals("arb", detail.arbiterId());
        assertEquals("arb2", detail.finalReviewerId());
        assertEquals("孙复核", detail.finalReviewer());
        TaskListItem item = service.myTasks("cred-mgr", SystemType.ANNOTATION, 1, 20)
                .data().tasks().stream()
                .filter(task -> result.data().taskId().equals(task.id()))
                .findFirst().orElseThrow();
        assertEquals("arb", item.arbiterId());
        assertEquals("arb2", item.finalReviewerId());
        assertEquals("孙复核", item.finalReviewer());
    }

    @Test
    void createRejectsFinalReviewerWithoutArbiterRole() {
        CreateTaskCommand command = new CreateTaskCommand(
                "合同标注", "说明", "2030-01-01 10:00:00", "v1.2", "d1",
                List.of("a1", "a2"), "arb", true, TaskWorkflow.full(), null, "a1");

        AppResult<TaskIdView> result = service.create("cred-mgr", command);

        assertFalse(result.success());
        assertEquals("所选最终审核人不存在或没有仲裁员角色", result.message());
        assertTrue(tasks.tasks.isEmpty());
    }

    @Test
    void updateFinalReviewerFollowsNewArbiterWhenUnsetOrKeepsCustomReviewer() {
        tasks.put(task("t1", TaskStatus.PUBLISHED));

        AppResult<Void> follow = service.update("cred-mgr", "t1", new UpdateTaskCommand(
                null, null, null, null, "arb2", null, null, null));
        assertTrue(follow.success(), follow.message());
        assertEquals("arb2", tasks.tasks.get("t1").arbiterId());
        assertEquals("arb2", tasks.tasks.get("t1").effectiveFinalReviewerId());

        AnnotationTask custom = new AnnotationTask("t2", SystemType.ANNOTATION, "复核任务", "说明",
                LocalDateTime.of(2030, 1, 1, 10, 0), "v1.2", "d1", List.of("a1", "a2"),
                "arb", TaskStatus.PUBLISHED, true, "mgr", null, null, TaskWorkflow.full(), "arb2");
        tasks.put(custom);

        AppResult<Void> keep = service.update("cred-mgr", "t2", new UpdateTaskCommand(
                null, null, null, null, "arb3", null, null, null));
        assertTrue(keep.success(), keep.message());
        assertEquals("arb3", tasks.tasks.get("t2").arbiterId());
        assertEquals("arb2", tasks.tasks.get("t2").effectiveFinalReviewerId());

        AppResult<Void> invalid = service.update("cred-mgr", "t2", new UpdateTaskCommand(
                null, null, null, null, "arb3", null, null, null, null, null, "a1"));
        assertFalse(invalid.success());
        assertEquals("所选最终审核人不存在或没有仲裁员角色", invalid.message());
    }

    @Test
    void finalReviewerSeesTaskInMyTasksAndCanViewDetail() {
        AnnotationTask assigned = new AnnotationTask("t9", SystemType.ANNOTATION, "复核任务", "说明",
                LocalDateTime.of(2030, 1, 1, 10, 0), "v1.2", "d1", List.of("a1", "a2"),
                "arb", TaskStatus.PUBLISHED, true, "mgr", null, null, TaskWorkflow.full(), "arb2");
        tasks.put(assigned);

        AppResult<TaskListView> finalReviewer = service.myTasks("cred-arb2",
                SystemType.ANNOTATION, 1, 20);
        assertTrue(finalReviewer.success());
        assertEquals(1, finalReviewer.data().tasks().size());
        assertEquals("t9", finalReviewer.data().tasks().get(0).id());

        AppResult<TaskDetailView> detail = service.detail("cred-arb2", "t9");
        assertTrue(detail.success());
        assertEquals("arb2", detail.data().finalReviewerId());

        AppResult<TaskListView> unrelatedArbiter = service.myTasks("cred-arb3",
                SystemType.ANNOTATION, 1, 20);
        assertTrue(unrelatedArbiter.success());
        assertTrue(unrelatedArbiter.data().tasks().isEmpty());
    }

    private static TaskRound openRound(String roundId, String taskId, String documentId,
                                       RoundType type, int sequence) {
        return new TaskRound(roundId, taskId, documentId, type, sequence, "OPEN",
                LocalDateTime.of(2026, 9, 1, 9, 0), null);
    }

    private static Submission submission(String taskId, String documentId, String roundId,
                                         String annotatorId, String content,
                                         LocalDateTime submittedAt) {
        return new Submission("s-" + roundId + "-" + annotatorId, taskId, documentId,
                RoundType.CUTTING, roundId, annotatorId, submittedAt, "v1.2", content,
                SubmissionStatus.SUBMITTED, null);
    }

    private static AnnotationTask multiDocumentTask(String id, TaskStatus status) {
        return new AnnotationTask(id, SystemType.ANNOTATION, "多文书任务", "说明",
                LocalDateTime.of(2030, 1, 1, 10, 0), "v1.2", List.of("d1", "d2"),
                List.of("liu", "chen"), "arb", status, true, "mgr", null, null,
                TaskWorkflow.full());
    }

    private CreateTaskCommand createCommand(boolean draft) {
        return createCommand(draft, TaskWorkflow.full());
    }

    private CreateTaskCommand createCommand(boolean draft, TaskWorkflow workflow) {
        return new CreateTaskCommand("合同标注", "说明", "2030-01-01 10:00:00", "v1.2",
                "d1", List.of("a1", "a2"), "arb", draft, workflow);
    }

    private static Account account(String id, String login, String name, IdentityType identity) {
        return new Account(id, login, "pw", name, "课程组", AccountStatus.ENABLED,
                List.of(new Role(identity.name(), identity.name(), SystemType.ANNOTATION)));
    }

    private static AnnotationTask task(String id, TaskStatus status) {
        return task(id, status, TaskWorkflow.full());
    }

    private static AnnotationTask task(String id, TaskStatus status, TaskWorkflow workflow) {
        return task(id, status, workflow, List.of("a1", "a2"));
    }

    private static AnnotationTask task(String id, TaskStatus status, TaskWorkflow workflow,
                                       List<String> annotatorIds) {
        return new AnnotationTask(id, SystemType.ANNOTATION, "合同标注", "说明",
                LocalDateTime.of(2030, 1, 1, 10, 0), "v1.2", List.of("d1"),
                annotatorIds, "arb", status, true, "mgr", null, null, workflow);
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
        private final Map<String, Account> accounts;

        private FakeAccountRepository(List<Account> accounts) {
            this.accounts = accounts.stream().collect(Collectors.toMap(Account::accountId, a -> a));
        }

        @Override
        public Optional<Account> findById(String accountId) {
            return Optional.ofNullable(accounts.get(accountId));
        }

        @Override
        public Optional<Account> findByAccount(String account) {
            return accounts.values().stream().filter(a -> a.account().equals(account)).findFirst();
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
        public void saveChangeLog(AccountChangeLog log) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeIdentityRule implements IdentityRule {
        private boolean enabled = true;

        @Override
        public boolean hasRole(Account account, IdentityType identity) {
            return account.roles().stream().anyMatch(role -> role.code().equals(identity.name()));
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

    private static final class FakeTaskRepository implements TaskRepository {
        private final Map<String, AnnotationTask> tasks = new LinkedHashMap<>();
        private final Map<String, TaskAssignment> assignments = new LinkedHashMap<>();
        private final Map<String, TaskRound> rounds = new LinkedHashMap<>();
        private final List<String> closedRounds = new ArrayList<>();
        private final List<TaskChangeLog> changeLogs = new ArrayList<>();
        private TaskProgress progress = new TaskProgress(0, 0, 0, 0, 0);
        private TaskStatus lastStatusUpdate;
        private boolean managerQueried;
        private boolean annotatorQueried;
        private boolean arbiterQueried;
        private boolean findAllQueried;
        private SystemType lastFindAllSystem;
        private int sequence;

        private void put(AnnotationTask task) {
            tasks.put(task.taskId(), task);
        }

        @Override
        public String save(AnnotationTask task) {
            String id = task.taskId() != null ? task.taskId() : "t" + (tasks.size() + 1);
            tasks.put(id, new AnnotationTask(id, task.system(), task.name(), task.description(),
                    task.deadline(), task.guideVersion(), task.documentId(), task.annotatorIds(),
                    task.arbiterId(), task.status(), task.draftAllowed(), task.publisherId(),
                    task.publishedAt(), task.withdrawReason(), task.workflow(),
                    task.effectiveFinalReviewerId()));
            return id;
        }

        @Override
        public Optional<AnnotationTask> findById(String taskId) {
            return Optional.ofNullable(tasks.get(taskId));
        }

        @Override
        public void update(String taskId, AnnotationTask changes, String operatorId, LocalDateTime time) {
            AnnotationTask old = tasks.get(taskId);
            tasks.put(taskId, new AnnotationTask(taskId, old.system(), changes.name(), changes.description(),
                    changes.deadline(), changes.guideVersion(), changes.documentId(), changes.annotatorIds(),
                    changes.arbiterId(), changes.status(), changes.draftAllowed(), old.publisherId(),
                    changes.publishedAt(), changes.withdrawReason(), changes.workflow(),
                    changes.effectiveFinalReviewerId()));
        }

        @Override
        public void updateStatus(String taskId, TaskStatus status, String operatorId, LocalDateTime time) {            AnnotationTask old = tasks.get(taskId);
            lastStatusUpdate = status;
            LocalDateTime publishedAt = (status == TaskStatus.PUBLISHED
                    || status == TaskStatus.CUTTING_CONFIRMED) && old.publishedAt() == null
                    ? time : old.publishedAt();
            tasks.put(taskId, new AnnotationTask(taskId, old.system(), old.name(), old.description(),
                    old.deadline(), old.guideVersion(), old.documentId(), old.annotatorIds(),
                    old.arbiterId(), status, old.draftAllowed(), old.publisherId(),
                    publishedAt, old.withdrawReason(), old.workflow(), old.finalReviewerId()));
        }

        @Override
        public void delete(String taskId) {
            tasks.remove(taskId);
            assignments.remove(taskId);
            rounds.entrySet().removeIf(entry -> entry.getValue().taskId().equals(taskId));
        }

        @Override
        public void saveAssignment(String taskId, List<String> annotatorIds, String arbiterId, LocalDateTime time) {            assignments.put(taskId, new TaskAssignment(taskId, annotatorIds, arbiterId, time));
        }

        @Override
        public Optional<TaskAssignment> findAssignment(String taskId) {
            return Optional.ofNullable(assignments.get(taskId));
        }

        @Override
        public String saveRound(TaskRound round) {
            String id = round.roundId();
            if (id == null) {
                do {
                    id = "r" + (++sequence);
                } while (rounds.containsKey(id));
            }
            rounds.put(id, new TaskRound(id, round.taskId(), round.documentId(), round.type(),
                    round.sequence(), round.status(), round.openedAt(), round.closedAt()));
            return id;
        }

        @Override
        public Optional<TaskRound> findRound(String roundId) {
            return Optional.ofNullable(rounds.get(roundId));
        }

        @Override
        public Optional<TaskRound> findCurrentRound(String taskId, String documentId, RoundType type) {
            return rounds.values().stream()
                    .filter(r -> r.taskId().equals(taskId) && r.documentId().equals(documentId))
                    .filter(r -> type == null || r.type() == type)
                    .filter(r -> r.closedAt() == null)
                    .max(Comparator.comparingInt(TaskRound::sequence));
        }

        @Override
        public List<TaskRound> findRounds(String taskId, String documentId) {
            return rounds.values().stream()
                    .filter(r -> r.taskId().equals(taskId) && r.documentId().equals(documentId))
                    .sorted(Comparator.comparingInt(TaskRound::sequence))
                    .toList();
        }

        @Override
        public void closeRound(String roundId, LocalDateTime time) {
            TaskRound old = rounds.get(roundId);
            rounds.put(roundId, new TaskRound(old.roundId(), old.taskId(), old.documentId(), old.type(),
                    old.sequence(), "CLOSED", old.openedAt(), time));
            closedRounds.add(roundId);
        }

        @Override
        public PageResult<AnnotationTask> findByManager(String managerId, int page, int size) {
            managerQueried = true;
            return page(tasks.values().stream().filter(t -> managerId.equals(t.publisherId())).toList(), page, size);
        }

        @Override
        public PageResult<AnnotationTask> findByManager(String managerId, String keyword, int page, int size) {
            managerQueried = true;
            String query = keyword == null ? "" : keyword;
            return page(tasks.values().stream()
                    .filter(t -> managerId.equals(t.publisherId()))
                    .filter(t -> contains(t.name(), query) || contains(t.description(), query))
                    .toList(), page, size);
        }

        private static boolean contains(String value, String query) {
            return value != null && value.contains(query);
        }

        @Override
        public PageResult<AnnotationTask> findByArbiter(String arbiterId, int page, int size) {
            arbiterQueried = true;
            return page(tasks.values().stream()
                    .filter(t -> arbiterId.equals(t.arbiterId())
                            || arbiterId.equals(t.effectiveFinalReviewerId()))
                    .filter(t -> t.status() != TaskStatus.DRAFT
                            && t.status() != TaskStatus.WITHDRAWN)
                    .toList(), page, size);
        }

        @Override
        public PageResult<AnnotationTask> findByAnnotator(String annotatorId, int page, int size) {
            annotatorQueried = true;
            return page(tasks.values().stream()
                    .filter(t -> t.status() != TaskStatus.DRAFT
                            && t.status() != TaskStatus.WITHDRAWN)
                    .filter(t -> t.annotatorIds().contains(annotatorId)).toList(), page, size);
        }

        @Override
        public PageResult<AnnotationTask> findAll(SystemType system, int page, int size) {
            findAllQueried = true;
            lastFindAllSystem = system;
            return page(tasks.values().stream().filter(t -> t.system() == system).toList(), page, size);
        }

        @Override
        public TaskProgress findProgress(String taskId) {
            return progress;
        }

        @Override
        public void saveChangeLog(TaskChangeLog log) {
            changeLogs.add(log);
        }

        private static PageResult<AnnotationTask> page(List<AnnotationTask> all, int page, int size) {
            int from = Math.max(0, (page - 1) * size);
            int to = Math.min(all.size(), from + size);
            List<AnnotationTask> records = from >= all.size() ? List.of() : all.subList(from, to);
            return new PageResult<>(records, all.size(), page, size);
        }
    }

    private static final class FakeAnnotationRepository implements AnnotationRepository {
        private final List<Submission> submissions = new ArrayList<>();
        private String lastQueriedRoundId;

        @Override
        public List<Submission> findSubmissions(String taskId, String documentId, RoundType round, String annotatorId) {
            return submissions.stream()
                    .filter(s -> s.taskId().equals(taskId))
                    .filter(s -> documentId == null || documentId.equals(s.documentId()))
                    .filter(s -> round == null || round == s.round())
                    .filter(s -> annotatorId == null || annotatorId.equals(s.annotatorId()))
                    .toList();
        }

        @Override
        public String saveCutVersion(CutVersion version) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CutVersion> findCutVersion(String versionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CutVersion> findCutVersion(String taskId, String documentId, String annotatorId, RoundType round) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CutVersion> findCutVersionByRound(String roundId, String annotatorId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveElements(String cutVersionId, List<Element> elements) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Element> findElements(String cutVersionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Element> findElementsByVersion(String elementVersionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<String> findLatestElementVersion(String cutVersionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveRelations(String elementVersionId, List<Relation> relations) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Relation> findRelations(String elementVersionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Relation> findRelationsByVersion(String relationVersionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<String> findLatestRelationVersion(String elementVersionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveDiagram(Diagram diagram) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Diagram> findDiagram(String diagramId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Diagram> findDiagramByRelationVersion(String relationVersionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Diagram> findDiagramByRound(String roundId, String annotatorId) {
            throw new UnsupportedOperationException();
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
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveDraft(Draft draft) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Draft> findDraft(String taskId, String documentId, String annotatorId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Draft> findDraftByRound(String roundId, String annotatorId) {
            throw new UnsupportedOperationException();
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
        public Optional<Submission> findSubmissionByRequest(String annotatorId, String requestId) {
            return Optional.empty();
        }

        @Override
        public List<Submission> findSubmissionsByRound(String roundId, String annotatorId) {
            lastQueriedRoundId = roundId;
            return submissions.stream()
                    .filter(s -> s.roundId().equals(roundId))
                    .filter(s -> annotatorId == null || annotatorId.equals(s.annotatorId()))
                    .toList();
        }

        @Override
        public void updateSubmissionStatus(String submissionId, SubmissionStatus status, String returnReason, String auditNote) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeGuideRepository implements GuideRepository {
        private final Map<String, String> references = new HashMap<>();

        @Override
        public Optional<GuideVersion> findVersion(String version) {
            return Optional.of(new GuideVersion(version, "课程组", LocalDateTime.now(), "u",
                    "ACTIVE", List.of(), List.of(), List.of(), null, null));
        }

        @Override
        public List<GuideVersion> findAvailable() {
            return List.of();
        }

        @Override
        public List<GuideVersion> findAll() {
            return List.of();
        }

        @Override
        public String saveVersion(GuideVersion version) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveReference(String objectType, String objectId, String version) {
            references.put(objectType + "|" + objectId, version);
        }

        @Override
        public Optional<String> findReference(String objectType, String objectId) {
            return Optional.ofNullable(references.get(objectType + "|" + objectId));
        }

        @Override
        public void saveReadingRecord(ReadingRecord record) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ReadingRecord> findReadingRecord(String userId, String version) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeDocumentRepository implements DocumentRepository {
        private final Map<String, Document> documents = new HashMap<>();

        private void put(Document document) {
            documents.put(document.documentId(), document);
        }

        @Override
        public String save(Document document) {
            put(document);
            return document.documentId();
        }

        @Override
        public Optional<Document> findById(String documentId) {
            return Optional.ofNullable(documents.get(documentId));
        }

        @Override
        public Optional<Document> findByCaseNo(String caseNo) {
            return documents.values().stream()
                    .filter(document -> caseNo.equals(document.caseNo()))
                    .findFirst();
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

    private static final class FakeTaskRule implements TaskRule {
        private List<String> missing = List.of();
        private TaskStatus lastCurrent;
        private TaskAction lastAction;

        @Override
        public String recognizeDocumentType(String selectedType, byte[] file) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TextRange locateReasoning(String text, String documentType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CaseInfo parseCaseInfo(String text, String documentType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> checkCaseInfo(String documentType, CaseInfo info) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> checkPublish(AnnotationTask draft) {
            if (!missing.isEmpty()) {
                return missing;
            }
            List<String> result = new ArrayList<>();
            if (draft.annotatorIds() == null || draft.annotatorIds().isEmpty()
                    || (draft.workflow().arbitrationRequired()
                    && draft.annotatorIds().stream().distinct().count() < 2)) {
                result.add("标注员");
            }
            return result;
        }

        @Override
        public TaskStatus nextStatus(TaskStatus current, TaskAction action) {
            lastCurrent = current;
            lastAction = action;
            return switch (action) {
                case PUBLISH -> TaskStatus.PUBLISHED;
                case WITHDRAW -> TaskStatus.WITHDRAWN;
                case REOPEN -> TaskStatus.REOPENED;
                case UPDATE -> current;
                default -> current;
            };
        }

        @Override
        public TaskStatus publishStatus(TaskWorkflow workflow) {
            return workflow != null && !workflow.cuttingRequired()
                    ? TaskStatus.CUTTING_CONFIRMED : TaskStatus.PUBLISHED;
        }

        @Override
        public TaskProgress progress(String taskId, List<Submission> submissions) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean canSubmit(LocalDateTime deadline, LocalDateTime now) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean hasEnoughAnnotators(List<String> annotatorIds) {
            return annotatorIds != null && annotatorIds.size() >= 2;
        }

        @Override
        public boolean hasSingleArbiter(String arbiterId) {
            return arbiterId != null && !arbiterId.isBlank();
        }
    }
}
