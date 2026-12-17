package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.Document;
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
import com.seii.legal.function.support.AllowedActionResolver;
import com.seii.legal.function.support.ConflictStatsProvider;
import com.seii.legal.function.support.DocumentUsagePolicy;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.FunctionHelpers;
import com.seii.legal.function.support.RoundPolicy;
import com.seii.legal.function.support.TaskDocumentAdapter;
import com.seii.legal.function.support.TaskQueryDispatcher;
import com.seii.legal.function.support.TaskStateResolver;
import com.seii.legal.function.support.TaskStateSnapshot;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.task.TaskRule;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskAppService {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String TASK_REFERENCE = "TASK";
    private static final String ONLY_MANAGER = "只有任务管理者可以执行该操作";
    private static final String TASK_MISSING = "任务不存在";
    private static final String NO_ACCESS = "无权查看该任务";
    private static final String CONFIRMED = "任务已确认";
    private static final String NO_IDENTITY = "没有可进入的身份，请重新选择";
    private static final String NO_ROLE = "账号没有该身份";
    private static final String SUBMITTED = "已提交";
    private static final String NOT_SUBMITTED = "未提交";
    private static final String RETURNED = "RETURNED";
    private static final String NO_ROUND = "无轮次";
    private static final String DEADLINE_PAST = "截止时间不能早于当前时间";
    private static final String DEADLINE_MISSING = "缺少：截止时间";
    private static final String NAME_MISSING = "任务名称不能为空";
    private static final String PROGRESS_FORBIDDEN = "当前身份不能查看任务进度";
    private static final Set<IdentityType> PROGRESS_IDENTITIES = Set.of(
            IdentityType.TASK_MANAGER,
            IdentityType.ANNOTATOR,
            IdentityType.ARBITER,
            IdentityType.ADMIN);
    private static final AllowedActionResolver ACTIONS = new AllowedActionResolver();

    private final AuthActionTemplate authTemplate;
    private final AccountRepository accountRepository;
    private final IdentityRule identityRule;
    private final TaskRepository taskRepository;
    private final AnnotationRepository annotationRepository;
    private final GuideRepository guideRepository;
    private final TaskRule taskRule;
    private final TaskDocumentAdapter documentAdapter;
    private final TaskQueryDispatcher queryDispatcher;
    private final DocumentRepository documentRepository;
    private final RoundPolicy roundPolicy;
    private final TaskLifecycleService lifecycle;
    private final ApplicationEventPublisher eventPublisher;
    private final ConflictStatsProvider conflictStatsProvider;
    private final DocumentUsagePolicy documentUsage;
    private final TaskStateResolver stateResolver;

    public TaskAppService(AuthActionTemplate authTemplate, AccountRepository accountRepository,
                          IdentityRule identityRule, TaskRepository taskRepository,
                          AnnotationRepository annotationRepository, GuideRepository guideRepository,
                          TaskRule taskRule, TaskDocumentAdapter documentAdapter,
                          TaskQueryDispatcher queryDispatcher, DocumentRepository documentRepository,
                          RoundPolicy roundPolicy, TaskLifecycleService lifecycle,
                          ApplicationEventPublisher eventPublisher,
                          ConflictStatsProvider conflictStatsProvider,
                          DocumentUsagePolicy documentUsage,
                          TaskStateResolver stateResolver) {
        this.authTemplate = authTemplate;
        this.accountRepository = accountRepository;
        this.identityRule = identityRule;
        this.taskRepository = taskRepository;
        this.annotationRepository = annotationRepository;
        this.guideRepository = guideRepository;
        this.taskRule = taskRule;
        this.documentAdapter = documentAdapter;
        this.queryDispatcher = queryDispatcher;
        this.documentRepository = documentRepository;
        this.roundPolicy = roundPolicy;
        this.lifecycle = lifecycle;
        this.eventPublisher = eventPublisher;
        this.conflictStatsProvider = conflictStatsProvider;
        this.documentUsage = documentUsage;
        this.stateResolver = stateResolver;
    }

    @Transactional
    public AppResult<TaskIdView> create(String credential, CreateTaskCommand command) {
        return authTemplate.execute(credential, Set.of(IdentityType.TASK_MANAGER), null, null,
                ONLY_MANAGER, ctx -> {
                    LoginUser user = ctx.user();
                    TaskWorkflow workflow = command.workflow() == null
                            ? TaskWorkflow.full() : command.workflow().normalized();
                    List<String> annotatorIds = safeList(command.annotatorIds());
                    if (!taskRule.hasEnoughAnnotators(annotatorIds, workflow.arbitrationRequired())) {
                        return AppResult.fail(workflow.arbitrationRequired()
                                ? "至少需要两名标注员" : "至少需要一名标注员");
                    }
                    if (!taskRule.hasSingleArbiter(command.arbiterId())) {
                        return AppResult.fail("请选择一名仲裁员");
                    }
                    for (String annotatorId : annotatorIds) {
                        if (!hasRole(annotatorId, "ANNOTATOR")) {
                            return AppResult.fail("所选标注员不存在或没有标注员角色");
                        }
                    }
                    if (!hasRole(command.arbiterId(), "ARBITER")) {
                        return AppResult.fail("所选仲裁员不存在或没有仲裁员角色");
                    }
                    String finalReviewerId = command.finalReviewerId() == null
                            || command.finalReviewerId().isBlank()
                            ? command.arbiterId() : command.finalReviewerId().trim();
                    if (finalReviewerId.isBlank() || !hasRole(finalReviewerId, "ARBITER")) {
                        return AppResult.fail("所选最终审核人不存在或没有仲裁员角色");
                    }
                    LocalDateTime deadline = parseTime(command.deadline());
                    if (deadline != null && !deadline.isAfter(LocalDateTime.now())) {
                        return AppResult.fail(DEADLINE_PAST);
                    }
                    List<String> documentIds = documentAdapter.normalize(
                            command.documentId(), command.documentIds());
                    // FR-SUBMIT-01 / FR-ADJ-13：普通标注任务只有一份文书；
                    // 教学练习通过“多题目、每题一份文书”支持多文书场景。
                    if (documentIds.size() != 1) {
                        return AppResult.fail("普通标注任务只能包含一份文书");
                    }
                    for (String documentId : documentIds) {
                        String denied = documentUsage.taskDocumentError(user.accountId(), documentId);
                        if (denied != null) {
                            return AppResult.fail(denied);
                        }
                    }
                    SystemType system = user.system() != null ? user.system() : SystemType.ANNOTATION;
                    if (command.guideVersion() == null || command.guideVersion().isBlank()
                            || guideRepository.findVersion(command.guideVersion().trim()).isEmpty()) {
                        return AppResult.fail("所选指南版本不存在，请先在指南目录中导入");
                    }

                    AnnotationTask draft = new AnnotationTask(null, system, command.name(),
                            command.description(), deadline, command.guideVersion(), documentIds.get(0),
                            annotatorIds, command.arbiterId(), TaskStatus.DRAFT, true,
                            user.accountId(), null, null, workflow, finalReviewerId);
                    List<String> missing = taskRule.checkPublish(draft);
                    if (missing != null && !missing.isEmpty()) {
                        return AppResult.fail("缺少：" + String.join("、", missing));
                    }

                    TaskStatus status = TaskStatus.DRAFT;
                    LocalDateTime publishedAt = null;
                    if (!command.draft()) {
                        TaskStatus next = taskRule.nextStatus(
                                TaskStatus.DRAFT, TaskRule.TaskAction.PUBLISH);
                        TaskStatus published = next != null ? next : TaskStatus.PUBLISHED;
                        status = published == TaskStatus.PUBLISHED
                                ? taskRule.publishStatus(workflow) : published;
                        publishedAt = LocalDateTime.now();
                    }
                    AnnotationTask task = new AnnotationTask(null, system, command.name(),
                            command.description(), deadline, command.guideVersion(), documentIds.get(0),
                            annotatorIds, command.arbiterId(), status, true, user.accountId(),
                            publishedAt, null, workflow, finalReviewerId);
                    String taskId = taskRepository.save(task);
                    LocalDateTime now = LocalDateTime.now();
                    taskRepository.saveAssignment(taskId, annotatorIds, command.arbiterId(), now);
                    guideRepository.saveReference(TASK_REFERENCE, taskId, command.guideVersion());
                    // 每篇文书各自开启首轮，多文书任务互不阻塞。
                    lifecycle.ensureRounds(taskId, documentIds, workflow);
                    if (status != TaskStatus.DRAFT) {
                        // FR-TASK-03：发布后通知标注员和仲裁员；最终审核人独立时一并通知。
                        notifyPublished(taskId, command.name(), annotatorIds, command.arbiterId(),
                                finalReviewerId, documentIds.get(0));
                    }
                    return AppResult.ok(new TaskIdView(taskId),
                            ACTIONS.resolve(status, IdentityType.TASK_MANAGER));
                });
    }

    @Transactional
    public AppResult<Void> publish(String credential, String taskId) {
        return authTemplate.execute(credential, Set.of(IdentityType.TASK_MANAGER), taskId, null,
                ONLY_MANAGER, ctx -> {
                    AnnotationTask task = taskRepository.findById(taskId).orElse(null);
                    if (task == null) {
                        return AppResult.fail(TASK_MISSING);
                    }
                    if (!ctx.account().accountId().equals(task.publisherId())) {
                        return AppResult.fail(ONLY_MANAGER);
                    }
                    if (task.status() == TaskStatus.CONFIRMED) {
                        return AppResult.fail(CONFIRMED);
                    }
                    TaskStatus next = taskRule.nextStatus(
                            task.status(), TaskRule.TaskAction.PUBLISH);
                    if (next == null) {
                        return AppResult.fail("当前状态不能发布");
                    }
                    List<String> missing = taskRule.checkPublish(task);
                    if (missing != null && !missing.isEmpty()) {
                        return AppResult.fail("缺少：" + String.join("、", missing));
                    }
                    TaskStatus target = next == TaskStatus.PUBLISHED
                            ? taskRule.publishStatus(task.workflow()) : next;
                    taskRepository.updateStatus(taskId, target, ctx.user().accountId(),
                            LocalDateTime.now());
                    // 撤回后再发布必须开新轮，旧提交只作为只读历史；草稿发布只补建缺失的首轮。
                    if (task.status() == TaskStatus.WITHDRAWN) {
                        lifecycle.openNextRounds(task);
                    } else {
                        lifecycle.ensureRounds(taskId, task.documentIds(), task.workflow());
                    }
                    notifyPublished(taskId, task.name(), task.annotatorIds(), task.arbiterId(),
                            task.effectiveFinalReviewerId(), task.documentId());
                    return AppResult.ok(null, ACTIONS.resolve(target, IdentityType.TASK_MANAGER));
                });
    }

    @Transactional
    public AppResult<Void> update(String credential, String taskId, UpdateTaskCommand command) {
        return authTemplate.execute(credential, Set.of(IdentityType.TASK_MANAGER), taskId, null,
                ONLY_MANAGER, ctx -> {
                    AnnotationTask task = taskRepository.findById(taskId).orElse(null);
                    if (task == null) {
                        return AppResult.fail(TASK_MISSING);
                    }
                    if (!ctx.account().accountId().equals(task.publisherId())) {
                        return AppResult.fail(ONLY_MANAGER);
                    }
                    if (task.status() == TaskStatus.CONFIRMED) {
                        return AppResult.fail(CONFIRMED);
                    }
                    TaskStatus next = taskRule.nextStatus(
                            task.status(), TaskRule.TaskAction.UPDATE);
                    if (next == null) {
                        return AppResult.fail("当前状态不能修改");
                    }
                    String name = task.name();
                    if (command.name() != null) {
                        if (command.name().isBlank()) {
                            return AppResult.fail(NAME_MISSING);
                        }
                        name = command.name().trim();
                    }
                    String description = command.description() != null
                            ? command.description() : task.description();
                    LocalDateTime deadline = task.deadline();
                    if (command.deadline() != null) {
                        if (command.deadline().isBlank()) {
                            return AppResult.fail(DEADLINE_MISSING);
                        }
                        deadline = parseTime(command.deadline());
                        if (deadline == null) {
                            return AppResult.fail(DEADLINE_MISSING);
                        }
                        if (!deadline.isAfter(LocalDateTime.now())) {
                            return AppResult.fail(DEADLINE_PAST);
                        }
                    }
                    List<String> annotatorIds = new ArrayList<>(command.annotatorIds() != null
                            ? safeList(command.annotatorIds()) : safeList(task.annotatorIds()));
                    if (command.removeAnnotatorIds() != null && !command.removeAnnotatorIds().isEmpty()) {
                        annotatorIds.removeAll(command.removeAnnotatorIds());
                    }
                    String arbiterId = command.arbiterId() != null
                            ? command.arbiterId() : task.arbiterId();
                    boolean draftAllowed = command.stopReceiving() != null
                            ? !command.stopReceiving() : task.draftAllowed();
                    // 流程配置发布后锁定；草稿仍可调整。
                    TaskWorkflow workflow = task.workflow();
                    if (task.status() == TaskStatus.DRAFT && command.workflow() != null) {
                        workflow = command.workflow().normalized();
                    }
                    List<String> documentIds = command.documentIds() != null
                            && !command.documentIds().isEmpty()
                            ? documentAdapter.normalize(null, command.documentIds())
                            : task.documentIds();
                    if (documentIds.size() != 1) {
                        return AppResult.fail("普通标注任务只能包含一份文书");
                    }
                    if (task.status() != TaskStatus.DRAFT
                            && !documentIds.equals(safeList(task.documentIds()))) {
                        // 已发布任务的轮次、提交、裁定都绑定在原文书上；换文书只能撤回后重新创建。
                        return AppResult.fail("任务发布后不能更换文书，请撤回后重新创建任务");
                    }
                    List<String> existingDocuments = safeList(task.documentIds());
                    for (String documentId : documentIds) {
                        if (existingDocuments.contains(documentId)) {
                            continue;
                        }
                        String denied = documentUsage.taskDocumentError(
                                ctx.user().accountId(), documentId);
                        if (denied != null) {
                            return AppResult.fail(denied);
                        }
                    }
                    // 修改与创建必须使用同一套人员约束，不能在已发布任务上把双人仲裁改成单人。
                    if (!taskRule.hasEnoughAnnotators(annotatorIds, workflow.arbitrationRequired())) {
                        return AppResult.fail(workflow.arbitrationRequired()
                                ? "至少需要两名标注员" : "至少需要一名标注员");
                    }
                    for (String annotatorId : annotatorIds) {
                        if (!hasRole(annotatorId, "ANNOTATOR")) {
                            return AppResult.fail("所选标注员不存在或没有标注员角色");
                        }
                    }
                    if (!taskRule.hasSingleArbiter(arbiterId)) {
                        return AppResult.fail("请选择一名仲裁员");
                    }
                    if (!hasRole(arbiterId, "ARBITER")) {
                        return AppResult.fail("所选仲裁员不存在或没有仲裁员角色");
                    }
                    String oldEffectiveFinalReviewer = task.effectiveFinalReviewerId();
                    String finalReviewerId;
                    if (command.finalReviewerId() != null && !command.finalReviewerId().isBlank()) {
                        finalReviewerId = command.finalReviewerId().trim();
                    } else if (Objects.equals(oldEffectiveFinalReviewer, task.arbiterId())
                            && !Objects.equals(arbiterId, task.arbiterId())) {
                        // 原最终审核人沿用原仲裁员且本次未显式指定时，跟随新仲裁员变化。
                        finalReviewerId = arbiterId;
                    } else {
                        finalReviewerId = oldEffectiveFinalReviewer;
                    }
                    if (finalReviewerId == null || finalReviewerId.isBlank()) {
                        finalReviewerId = arbiterId;
                    }
                    if (!hasRole(finalReviewerId, "ARBITER")) {
                        return AppResult.fail("所选最终审核人不存在或没有仲裁员角色");
                    }
                    AnnotationTask changes = new AnnotationTask(task.taskId(), task.system(),
                            name, description, deadline, task.guideVersion(),
                            documentIds.get(0), annotatorIds, arbiterId, next, draftAllowed,
                            task.publisherId(), task.publishedAt(), task.withdrawReason(), workflow,
                            finalReviewerId);
                    LocalDateTime now = LocalDateTime.now();
                    taskRepository.update(taskId, changes, ctx.user().accountId(), now);
                    if (task.status() == TaskStatus.DRAFT
                            && (!Objects.equals(documentIds, task.documentIds())
                            || workflow.cuttingRequired() != task.workflow().cuttingRequired())) {
                        lifecycle.syncDraftRounds(taskId, task.documentIds(), documentIds, workflow);
                    }
                    if (command.annotatorIds() != null || command.arbiterId() != null
                            || command.removeAnnotatorIds() != null
                            || command.stopReceiving() != null) {
                        taskRepository.saveAssignment(taskId, annotatorIds, arbiterId, now);
                    }
                    if (command.arbiterReason() != null && !command.arbiterReason().isBlank()) {
                        taskRepository.saveChangeLog(new TaskChangeLog(taskId,
                                ctx.user().accountId(), now, "UPDATE", task.status(), next,
                                command.arbiterReason()));
                    }
                    return AppResult.ok(null, ACTIONS.resolve(next, IdentityType.TASK_MANAGER));
                });
    }

    @Transactional
    public AppResult<Void> withdraw(String credential, String taskId, WithdrawTaskCommand command) {
        return authTemplate.execute(credential, Set.of(IdentityType.TASK_MANAGER), taskId, null,
                ONLY_MANAGER, ctx -> {
                    AnnotationTask task = taskRepository.findById(taskId).orElse(null);
                    if (task == null) {
                        return AppResult.fail(TASK_MISSING);
                    }
                    if (!ctx.account().accountId().equals(task.publisherId())) {
                        return AppResult.fail(ONLY_MANAGER);
                    }
                    if (task.status() == TaskStatus.CONFIRMED) {
                        return AppResult.fail(CONFIRMED);
                    }
                    TaskStatus next = taskRule.nextStatus(
                            task.status(), TaskRule.TaskAction.WITHDRAW);
                    if (next == null) {
                        return AppResult.fail("当前状态不能撤回");
                    }
                    String reason = command != null ? command.reason() : null;
                    AnnotationTask changes = new AnnotationTask(task.taskId(), task.system(),
                            task.name(), task.description(), task.deadline(),
                            task.guideVersion(), task.documentId(), task.annotatorIds(),
                            task.arbiterId(), next, task.draftAllowed(), task.publisherId(),
                            task.publishedAt(), reason, task.workflow(),
                            task.effectiveFinalReviewerId());
                    LocalDateTime now = LocalDateTime.now();
                    taskRepository.update(taskId, changes, ctx.user().accountId(), now);
                    taskRepository.updateStatus(taskId, next, ctx.user().accountId(), now);
                    // 暂停当前轮：关闭 open 轮，保留历史提交只读，重新发布时再开新轮。
                    lifecycle.closeAllRounds(task);
                    return AppResult.ok(null, ACTIONS.resolve(next, IdentityType.TASK_MANAGER));
                });
    }

    @Transactional
    public AppResult<Void> delete(String credential, String taskId) {
        return authTemplate.execute(credential, Set.of(IdentityType.TASK_MANAGER), taskId, null,
                ONLY_MANAGER, ctx -> {
                    AnnotationTask task = taskRepository.findById(taskId).orElse(null);
                    if (task == null) {
                        return AppResult.fail(TASK_MISSING);
                    }
                    if (!ctx.account().accountId().equals(task.publisherId())) {
                        return AppResult.fail(ONLY_MANAGER);
                    }
                    // 仅未生效任务允许删除：草稿或已撤回，避免破坏已发布/已确认任务的历史数据。
                    if (task.status() != TaskStatus.DRAFT && task.status() != TaskStatus.WITHDRAWN) {
                        return AppResult.fail("只有草稿或已撤回任务可以删除");
                    }
                    // 已产生提交的撤回任务保留历史数据（提交记录外键指向轮次），不能物理删除。
                    if (task.status() == TaskStatus.WITHDRAWN && hasSubmissions(task)) {
                        return AppResult.fail("该任务已有提交记录，不能删除；可保留只读历史或重新发布");
                    }
                    taskRepository.delete(taskId);
                    return AppResult.ok(null, List.of());
                });
    }

    private boolean hasSubmissions(AnnotationTask task) {
        for (String documentId : safeList(task.documentIds())) {
            for (TaskRound round : taskRepository.findRounds(task.taskId(), documentId)) {
                List<Submission> submissions = annotationRepository.findSubmissionsByRound(
                        round.roundId(), null);
                if (submissions != null && !submissions.isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    @Transactional
    public AppResult<Void> reopen(String credential, String taskId, ReopenTaskCommand command) {
        return authTemplate.execute(credential, Set.of(IdentityType.TASK_MANAGER), taskId, null,
                ONLY_MANAGER, ctx -> {
                    AnnotationTask task = taskRepository.findById(taskId).orElse(null);
                    if (task == null) {
                        return AppResult.fail(TASK_MISSING);
                    }
                    if (!ctx.account().accountId().equals(task.publisherId())) {
                        return AppResult.fail(ONLY_MANAGER);
                    }
                    if (task.status() == TaskStatus.CONFIRMED) {
                        return AppResult.fail(CONFIRMED);
                    }
                    String documentId = command != null ? command.documentId() : null;
                    if (documentId != null && !documentId.isBlank()
                            && !safeList(task.documentIds()).contains(documentId)) {
                        return AppResult.fail("文书不属于该任务");
                    }
                    TaskStatus next = taskRule.nextStatus(
                            task.status(), TaskRule.TaskAction.REOPEN);
                    if (next == null) {
                        return AppResult.fail("当前状态不能重开");
                    }
                    // 只轮转目标文书，其他文书的当前轮不受影响。
                    lifecycle.reopen(task, documentId,
                            command != null ? command.round() : null);
                    taskRepository.updateStatus(taskId, next, ctx.user().accountId(),
                            LocalDateTime.now());
                    String reason = command == null || command.reason() == null
                            ? "" : "重开原因：" + command.reason();
                    String notifyDocumentId = documentId != null && !documentId.isBlank()
                            ? documentId : task.documentId();
                    notifyReopened(taskId, task.name(), task.annotatorIds(), reason,
                            notifyDocumentId);
                    return AppResult.ok(null, ACTIONS.resolve(next, IdentityType.TASK_MANAGER));
                });
    }

    @Transactional(readOnly = true)
    public AppResult<TaskListView> myTasks(String credential, SystemType system, int page, int size) {
        return myTasks(credential, system, null, page, size);
    }

    @Transactional(readOnly = true)
    public AppResult<TaskListView> myTasks(String credential, SystemType system, String keyword,
                                           int page, int size) {
        return authTemplate.execute(credential, null, null, null, null, ctx -> {
            LoginUser user = ctx.user();
            IdentityType identity = user.identity();
            if (identity == null) {
                return AppResult.fail(NO_IDENTITY);
            }
            if (!identityRule.hasRole(ctx.account(), identity)) {
                return AppResult.fail(NO_ROLE);
            }
            SystemType targetSystem = system != null
                    ? system
                    : (user.system() != null ? user.system() : SystemType.ANNOTATION);
            String safeKeyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
            PageResult<AnnotationTask> result = queryDispatcher.dispatch(
                    identity, user.accountId(), targetSystem, safeKeyword,
                    normalizePage(page), normalizeSize(size));
            List<TaskListItem> items = result.records().stream()
                    .filter(task -> identity != IdentityType.ANNOTATOR
                            || task.status() != TaskStatus.DRAFT)
                    .filter(task -> (identity != IdentityType.ANNOTATOR
                            && identity != IdentityType.ARBITER)
                            || task.status() != TaskStatus.WITHDRAWN)
                    .map(task -> toListItem(task, identity, user.accountId()))
                    .toList();
            return AppResult.ok(new TaskListView(items, result.total(), result.page(), result.size()));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<TaskDetailView> detail(String credential, String taskId) {
        return authTemplate.execute(credential, null, taskId, null, null, ctx -> {
            AnnotationTask task = taskRepository.findById(taskId).orElse(null);
            if (task == null) {
                return AppResult.fail(TASK_MISSING);
            }
            if (!canView(task, ctx.account())) {
                return AppResult.fail(NO_ACCESS);
            }
            TaskAssignment assignment = taskRepository.findAssignment(taskId).orElse(null);
            List<String> annotators = displayNames(assignment != null
                    ? assignment.annotatorIds() : task.annotatorIds());
            String arbiterId = assignment != null ? assignment.arbiterId() : task.arbiterId();
            String arbiter = displayName(arbiterId);
            String finalReviewerId = task.effectiveFinalReviewerId();
            String finalReviewer = displayName(finalReviewerId);
            String publisher = accountRepository.findById(task.publisherId())
                    .map(Account::name).orElse(task.publisherId());
            TaskRound currentRound = currentRoundOf(task);
            TaskStateSnapshot state = stateResolver.resolve(task);
            TaskDetailView view = new TaskDetailView(task.taskId(), task.name(),
                    task.description(), formatTime(task.deadline()), task.guideVersion(),
                    documentAdapter.toDocumentId(task.documentIds()),
                    task.documentIds() == null ? List.of() : task.documentIds(),
                    annotators, arbiter,
                    task.status(), publisher, formatTime(task.publishedAt()),
                    task.withdrawReason(), task.annotatorIds(), task.workflow(),
                    taskDocuments(task),
                    currentRound == null ? null : currentRound.type(),
                    currentRound == null ? null : currentRound.sequence(),
                    currentRound == null ? null : currentRound.roundId(),
                    state.phaseName(), state.phaseLabel(), state.reopened(), state.returned(),
                    state.annotatorsSubmitted(), state.roundSubmitted(),
                    state.pendingArbitration(), state.pendingDiagramReview(),
                    state.pendingFinalConfirm(),
                    arbiterId, finalReviewerId, finalReviewer);
            return AppResult.ok(view, ACTIONS.resolve(task.status(), ctx.user().identity()));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<TaskProgressView> progress(String credential, String taskId) {
        return authTemplate.execute(credential, null, taskId, null, null, ctx -> {
            AnnotationTask task = taskRepository.findById(taskId).orElse(null);
            if (task == null) {
                return AppResult.fail(TASK_MISSING);
            }
            IdentityType identity = ctx.user().identity();
            if (identity == null || !PROGRESS_IDENTITIES.contains(identity)) {
                return AppResult.fail(PROGRESS_FORBIDDEN);
            }
            if (!canView(task, ctx.account())) {
                return AppResult.fail(NO_ACCESS);
            }
            TaskAssignment assignment = taskRepository.findAssignment(taskId).orElse(null);
            List<String> annotatorIds = distinct(assignment != null
                    ? assignment.annotatorIds() : task.annotatorIds());
            TaskStateSnapshot state = stateResolver.resolve(task);
            List<TaskRound> rounds = roundPolicy.currentRounds(taskRepository, task);
            Map<String, List<Submission>> submissionsByRound = new HashMap<>();
            List<Submission> submissions = new ArrayList<>();
            for (TaskRound round : rounds) {
                List<Submission> current = annotationRepository.findSubmissionsByRound(
                        round.roundId(), null);
                List<Submission> safeCurrent = current == null ? List.of() : current;
                submissionsByRound.put(round.roundId(), safeCurrent);
                submissions.addAll(safeCurrent);
            }
            Map<String, Map<String, Submission>> byRound = latestByRound(submissions);

            // 统计单位为“文书 × 标注员”：多文书任务不会把同一标注员重复计成多人。
            int documentCount = rounds.isEmpty()
                    ? Math.max(1, safeList(task.documentIds()).size()) : rounds.size();
            int annotatorCount = annotatorIds.size();
            int due = documentCount * annotatorCount;
            int submissionCount = 0;
            int confirmedDocumentCount = 0;
            for (TaskRound round : rounds) {
                Map<String, Submission> perRound = byRound.getOrDefault(round.roundId(), Map.of());
                boolean allSubmitted = true;
                for (String annotatorId : annotatorIds) {
                    Submission submission = perRound.get(annotatorId);
                    if (submission == null || !RoundPolicy.active(submission)) {
                        allSubmitted = false;
                        continue;
                    }
                    submissionCount++;
                }
                if (allSubmitted && !annotatorIds.isEmpty()) {
                    confirmedDocumentCount++;
                }
            }

            List<AnnotatorProgress> annotators = new ArrayList<>();
            for (String annotatorId : annotatorIds) {
                String name = accountRepository.findById(annotatorId)
                        .map(Account::name).orElse(annotatorId);
                boolean submittedAll = !rounds.isEmpty();
                LocalDateTime latestSubmittedAt = null;
                Submission latestReturned = null;
                for (TaskRound round : rounds) {
                    List<Submission> own = submissionsByRound.getOrDefault(round.roundId(), List.of())
                            .stream()
                            .filter(item -> item != null
                                    && annotatorId.equals(item.annotatorId())
                                    && round.roundId().equals(item.roundId()))
                            .toList();
                    Submission active = latestActiveSubmission(own);
                    if (active == null) {
                        submittedAll = false;
                        Submission latest = latestSubmission(own);
                        if (latest != null && latest.status() == SubmissionStatus.RETURNED
                                && (latestReturned == null
                                || isAfter(latest.submittedAt(), latestReturned.submittedAt()))) {
                            latestReturned = latest;
                        }
                        continue;
                    }
                    if (isAfter(active.submittedAt(), latestSubmittedAt)) {
                        latestSubmittedAt = active.submittedAt();
                    }
                }
                if (submittedAll) {
                    String submittedAt = formatTime(latestSubmittedAt);
                    annotators.add(new AnnotatorProgress(annotatorId, name,
                            submittedAt != null ? submittedAt : "", SUBMITTED, null));
                } else if (latestReturned != null) {
                    String submittedAt = formatTime(latestReturned.submittedAt());
                    annotators.add(new AnnotatorProgress(annotatorId, name,
                            submittedAt != null ? submittedAt : "", RETURNED,
                            latestReturned.returnReason()));
                } else {
                    annotators.add(new AnnotatorProgress(annotatorId, name, "",
                            NOT_SUBMITTED, null));
                }
            }

            TaskProgress progress = taskRepository.findProgress(taskId);
            int confirmed = progress != null ? progress.confirmedCount() : 0;
            int adjudicated = 0;
            int pending = 0;
            if (conflictStatsProvider != null) {
                // 与裁定页、最终就绪检查共用同一个冲突统计来源，避免三处数字不一致。
                for (String documentId : safeList(task.documentIds())) {
                    ConflictStatsProvider.ConflictStats stats =
                            conflictStatsProvider.documentStats(task, documentId);
                    adjudicated += stats.decided();
                    pending += stats.pending();
                }
            } else {
                adjudicated = progress != null ? progress.conflictCount() : 0;
                pending = Math.max(0, countConflictingRounds(submissions) - adjudicated);
            }
            TaskRound currentRound = rounds.isEmpty() ? null : rounds.get(0);
            TaskProgressView view = new TaskProgressView(
                    due, submissionCount, Math.max(0, due - submissionCount),
                    adjudicated + pending, confirmed, annotators, adjudicated, pending,
                    annotatorCount, documentCount, submissionCount,
                    confirmedDocumentCount,
                    currentRound == null ? null : currentRound.type(),
                    currentRound == null ? null : currentRound.sequence(),
                    taskDocuments(task), task.status(),
                    state.annotatorsSubmitted(), state.roundSubmitted(),
                    state.pendingArbitration(),
                    state.phaseName(), state.phaseLabel(), state.reopened(), state.returned(),
                    state.pendingDiagramReview(), state.pendingFinalConfirm());
            return AppResult.ok(view, ACTIONS.resolve(task.status(), ctx.user().identity()));
        });
    }

    private Map<String, Map<String, Submission>> latestByRound(List<Submission> submissions) {
        Map<String, Map<String, Submission>> result = new HashMap<>();
        for (Submission submission : submissions) {
            if (submission == null || submission.roundId() == null
                    || submission.annotatorId() == null) {
                continue;
            }
            Map<String, Submission> perRound = result.computeIfAbsent(
                    submission.roundId(), key -> new HashMap<>());
            Submission existing = perRound.get(submission.annotatorId());
            if (existing == null || isAfter(submission.submittedAt(), existing.submittedAt())) {
                perRound.put(submission.annotatorId(), submission);
            }
        }
        return result;
    }

    /** 统计提交内容不一致的轮次数，用于推导未裁定冲突数。 */
    private int countConflictingRounds(List<Submission> submissions) {
        Map<String, Submission> latest = new HashMap<>();
        for (Submission submission : submissions) {
            if (submission == null || submission.roundId() == null
                    || submission.annotatorId() == null) {
                continue;
            }
            if (submission.status() != com.seii.legal.common.enums.SubmissionStatus.SUBMITTED
                    && submission.status() != com.seii.legal.common.enums.SubmissionStatus.LOCKED) {
                continue;
            }
            String key = submission.roundId() + "|" + submission.annotatorId();
            Submission existing = latest.get(key);
            if (existing == null || isAfter(submission.submittedAt(), existing.submittedAt())) {
                latest.put(key, submission);
            }
        }
        Map<String, Set<String>> contentsByRound = new HashMap<>();
        for (Submission submission : latest.values()) {
            contentsByRound.computeIfAbsent(submission.roundId(), key -> new HashSet<>())
                    .add(String.valueOf(submission.content()));
        }
        int conflicts = 0;
        for (Set<String> contents : contentsByRound.values()) {
            if (contents.size() > 1) {
                conflicts++;
            }
        }
        return conflicts;
    }

    private static boolean isAfter(LocalDateTime left, LocalDateTime right) {
        if (left == null) {
            return false;
        }
        return right == null || left.isAfter(right);
    }

    private boolean canView(AnnotationTask task, Account account) {
        if (identityRule.hasRole(account, IdentityType.ADMIN)) {
            return true;
        }
        if (account.accountId().equals(task.publisherId())) {
            return true;
        }
        if (task.annotatorIds() != null && task.annotatorIds().contains(account.accountId())) {
            return true;
        }
        return account.accountId().equals(task.arbiterId())
                || account.accountId().equals(task.effectiveFinalReviewerId());
    }

    private TaskListItem toListItem(AnnotationTask task, IdentityType identity, String accountId) {
        TaskStateSnapshot state = stateResolver.resolve(task);
        List<TaskRound> rounds = roundPolicy.currentRounds(taskRepository, task);
        TaskRound currentRound = rounds.isEmpty() ? null : rounds.get(0);
        MySubmission mySubmission = identity == IdentityType.ANNOTATOR
                ? mySubmission(task, accountId) : MySubmission.none();
        String finalReviewerId = task.effectiveFinalReviewerId();
        return new TaskListItem(task.taskId(), task.name(), task.guideVersion(),
                formatTime(task.deadline()), task.status(), task.system() == SystemType.TEACHING,
                displayNames(task.annotatorIds()), displayName(task.arbiterId()),
                documentAdapter.toDocumentId(task.documentIds()), task.annotatorIds(),
                task.workflow(),
                currentRound == null ? null : currentRound.type(),
                currentRound == null ? null : currentRound.sequence(),
                currentRound == null ? null : currentRound.roundId(),
                mySubmission.status(), mySubmission.submittedAt() == null
                        ? null : formatTime(mySubmission.submittedAt()),
                taskDocuments(task),
                state.annotatorsSubmitted(), state.roundSubmitted(),
                state.pendingArbitration(),
                state.phaseName(), state.phaseLabel(), state.reopened(), state.returned(),
                state.pendingDiagramReview(), state.pendingFinalConfirm(),
                mySubmission.returnReason(),
                task.arbiterId(), finalReviewerId, displayName(finalReviewerId));
    }

    private TaskRound currentRoundOf(AnnotationTask task) {
        List<TaskRound> rounds = roundPolicy.currentRounds(taskRepository, task);
        return rounds.isEmpty() ? null : rounds.get(0);
    }

    /**
     * 我的提交状态按当前轮次统计：所有当前轮都已提交才算“已提交”；
     * 该轮没有 active 提交但存在最近 RETURNED 提交时为“RETURNED”并带退回原因；
     * 其余为“未提交”；没有可提交轮次时为“无轮次”。
     */
    private MySubmission mySubmission(AnnotationTask task, String accountId) {
        List<TaskRound> rounds = roundPolicy.currentRounds(taskRepository, task);
        if (rounds.isEmpty()) {
            return new MySubmission(NO_ROUND, null, null);
        }
        boolean allSubmitted = true;
        LocalDateTime latest = null;
        Submission latestReturned = null;
        for (TaskRound round : rounds) {
            List<Submission> own = annotationRepository.findSubmissionsByRound(
                            round.roundId(), accountId).stream()
                    .filter(submission -> submission != null
                            && round.roundId().equals(submission.roundId())
                            && accountId.equals(submission.annotatorId()))
                    .toList();
            Submission active = latestActiveSubmission(own);
            if (active == null) {
                allSubmitted = false;
                Submission latestOfRound = latestSubmission(own);
                if (latestOfRound != null
                        && latestOfRound.status() == SubmissionStatus.RETURNED
                        && (latestReturned == null
                        || isAfter(latestOfRound.submittedAt(), latestReturned.submittedAt()))) {
                    latestReturned = latestOfRound;
                }
                continue;
            }
            if (isAfter(active.submittedAt(), latest)) {
                latest = active.submittedAt();
            }
        }
        if (allSubmitted) {
            return new MySubmission(SUBMITTED, latest, null);
        }
        if (latestReturned != null) {
            return new MySubmission(RETURNED, latestReturned.submittedAt(),
                    latestReturned.returnReason());
        }
        return new MySubmission(NOT_SUBMITTED, null, null);
    }

    private static Submission latestSubmission(List<Submission> submissions) {
        Submission latest = null;
        if (submissions == null) {
            return null;
        }
        for (Submission submission : submissions) {
            if (submission == null) {
                continue;
            }
            if (latest == null || isAfter(submission.submittedAt(), latest.submittedAt())) {
                latest = submission;
            }
        }
        return latest;
    }

    private static Submission latestActiveSubmission(List<Submission> submissions) {
        Submission latest = null;
        if (submissions == null) {
            return null;
        }
        for (Submission submission : submissions) {
            if (!RoundPolicy.active(submission)) {
                continue;
            }
            if (latest == null || isAfter(submission.submittedAt(), latest.submittedAt())) {
                latest = submission;
            }
        }
        return latest;
    }

    private List<TaskDocumentView> taskDocuments(AnnotationTask task) {
        List<TaskDocumentView> documents = new ArrayList<>();
        for (String documentId : safeList(task.documentIds())) {
            Document document = documentRepository.findById(documentId).orElse(null);
            documents.add(new TaskDocumentView(documentId,
                    document != null && document.title() != null ? document.title() : documentId,
                    document != null ? document.caseNo() : null));
        }
        return documents;
    }

    private List<String> displayNames(List<String> accountIds) {
        if (accountIds == null) {
            return List.of();
        }
        return accountIds.stream().map(this::displayName).toList();
    }

    private String displayName(String accountId) {
        if (accountId == null) {
            return null;
        }
        return accountRepository.findById(accountId).map(Account::name).orElse(accountId);
    }

    private static LocalDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(value, TIME_FORMAT);
        } catch (DateTimeParseException first) {
            try {
                return LocalDateTime.parse(value);
            } catch (DateTimeParseException second) {
                throw new IllegalStateException("时间格式不正确");
            }
        }
    }

    private static String formatTime(LocalDateTime time) {
        return time != null ? time.format(TIME_FORMAT) : null;
    }

    private static List<String> safeList(List<String> values) {
        return values != null ? values : List.of();
    }

    private static List<String> distinct(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .toList();
    }

    private static int normalizePage(int page) {
        return FunctionHelpers.normalizePage(page);
    }

    private static int normalizeSize(int size) {
        return FunctionHelpers.normalizeSize(size);
    }

    private boolean hasRole(String accountId, String roleCode) {
        if (accountId == null || accountId.isBlank()) {
            return false;
        }
        return accountRepository.findById(accountId)
                .map(account -> account.roles() != null && account.roles().stream()
                        .anyMatch(role -> role != null && roleCode.equals(role.code())))
                .orElse(false);
    }

    private void notifyPublished(String taskId, String taskName,
                                 List<String> annotatorIds, String arbiterId,
                                 String finalReviewerId, String documentId) {
        List<String> receivers = new ArrayList<>(safeList(annotatorIds));
        if (arbiterId != null && !arbiterId.isBlank()) {
            receivers.add(arbiterId);
        }
        if (finalReviewerId != null && !finalReviewerId.isBlank()
                && !finalReviewerId.equals(arbiterId)
                && !receivers.contains(finalReviewerId)) {
            receivers.add(finalReviewerId);
        }
        String name = taskName == null || taskName.isBlank() ? "未命名任务" : taskName;
        String content = "任务《" + name + "》已发布，请查看当前轮次任务。定位：/task/progress?taskId="
                + taskId + (documentId == null || documentId.isBlank()
                ? "" : "&documentId=" + documentId);
        eventPublisher.publishEvent(new DomainNotificationEvent(
                receivers, "TASK_PUBLISHED", "新的标注任务", content, false));
    }

    private void notifyReopened(String taskId, String taskName,
                                List<String> annotatorIds, String reason, String documentId) {
        String name = taskName == null || taskName.isBlank() ? "未命名任务" : taskName;
        String content = "任务《" + name + "》已重开本轮，请修改后重新提交。"
                + (reason == null || reason.isBlank() ? "" : reason + " ")
                + "定位：/task/progress?taskId=" + taskId
                + (documentId == null || documentId.isBlank()
                ? "" : "&documentId=" + documentId);
        eventPublisher.publishEvent(new DomainNotificationEvent(
                safeList(annotatorIds), "TASK_REOPENED", "任务已重开", content, false));
    }

    private record MySubmission(String status, LocalDateTime submittedAt, String returnReason) {
        static MySubmission none() {
            return new MySubmission(null, null, null);
        }
    }
}
