package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskAssignment;
import com.seii.legal.data.entity.TaskChangeLog;
import com.seii.legal.data.entity.TaskProgress;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.task.AnnotatorProgress;
import com.seii.legal.function.dto.task.CreateTaskCommand;
import com.seii.legal.function.dto.task.ReopenTaskCommand;
import com.seii.legal.function.dto.task.TaskDetailView;
import com.seii.legal.function.dto.task.TaskIdView;
import com.seii.legal.function.dto.task.TaskListItem;
import com.seii.legal.function.dto.task.TaskListView;
import com.seii.legal.function.dto.task.TaskProgressView;
import com.seii.legal.function.dto.task.UpdateTaskCommand;
import com.seii.legal.function.dto.task.WithdrawTaskCommand;
import com.seii.legal.function.support.AllowedActionResolver;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.TaskDocumentAdapter;
import com.seii.legal.function.support.TaskQueryDispatcher;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.task.TaskRule;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskAppService {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String TASK_REFERENCE = "TASK";
    private static final String ROUND_OPEN = "OPEN";
    private static final String ONLY_MANAGER = "只有任务管理者可以执行该操作";
    private static final String TASK_MISSING = "任务不存在";
    private static final String NO_ACCESS = "无权查看该任务";
    private static final String CONFIRMED = "任务已确认";
    private static final String NO_IDENTITY = "没有可进入的身份，请重新选择";
    private static final String NO_ROLE = "账号没有该身份";
    private static final String SUBMITTED = "已提交";
    private static final String NOT_SUBMITTED = "未提交";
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

    public TaskAppService(AuthActionTemplate authTemplate, AccountRepository accountRepository,
                          IdentityRule identityRule, TaskRepository taskRepository,
                          AnnotationRepository annotationRepository, GuideRepository guideRepository,
                          TaskRule taskRule, TaskDocumentAdapter documentAdapter,
                          TaskQueryDispatcher queryDispatcher) {
        this.authTemplate = authTemplate;
        this.accountRepository = accountRepository;
        this.identityRule = identityRule;
        this.taskRepository = taskRepository;
        this.annotationRepository = annotationRepository;
        this.guideRepository = guideRepository;
        this.taskRule = taskRule;
        this.documentAdapter = documentAdapter;
        this.queryDispatcher = queryDispatcher;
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
                    LocalDateTime deadline = parseTime(command.deadline());
                    if (deadline != null && !deadline.isAfter(LocalDateTime.now())) {
                        return AppResult.fail(DEADLINE_PAST);
                    }
                    List<String> documentIds = documentAdapter.toDocumentIds(command.documentId());
                    SystemType system = user.system() != null ? user.system() : SystemType.ANNOTATION;

                    AnnotationTask draft = new AnnotationTask(null, system, command.name(),
                            command.description(), deadline, command.guideVersion(), documentIds,
                            annotatorIds, command.arbiterId(), TaskStatus.DRAFT, true,
                            user.accountId(), null, null, workflow);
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
                            command.description(), deadline, command.guideVersion(), documentIds,
                            annotatorIds, command.arbiterId(), status, true, user.accountId(),
                            publishedAt, null, workflow);
                    String taskId = taskRepository.save(task);
                    LocalDateTime now = LocalDateTime.now();
                    taskRepository.saveAssignment(taskId, annotatorIds, command.arbiterId(), now);
                    guideRepository.saveReference(TASK_REFERENCE, taskId, command.guideVersion());
                    if (!documentIds.isEmpty()) {
                        RoundType firstRound = workflow.cuttingRequired()
                                ? RoundType.CUTTING : RoundType.STRUCTURED;
                        taskRepository.saveRound(new TaskRound(null, taskId, documentIds.get(0),
                                firstRound, 1, ROUND_OPEN, now, null));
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
                    if (task.status() == TaskStatus.WITHDRAWN) {
                        return AppResult.fail("任务已撤回");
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
                    if (task.status() == TaskStatus.WITHDRAWN) {
                        return AppResult.fail("任务已撤回");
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
                    AnnotationTask changes = new AnnotationTask(task.taskId(), task.system(),
                            name, description, deadline, task.guideVersion(),
                            task.documentIds(), annotatorIds, arbiterId, next, draftAllowed,
                            task.publisherId(), task.publishedAt(), task.withdrawReason(), workflow);
                    LocalDateTime now = LocalDateTime.now();
                    taskRepository.update(taskId, changes, ctx.user().accountId(), now);
                    if (task.status() == TaskStatus.DRAFT
                            && workflow.cuttingRequired() != task.workflow().cuttingRequired()) {
                        refreshFirstRound(taskId, task.documentIds(), workflow, now);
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
                            task.guideVersion(), task.documentIds(), task.annotatorIds(),
                            task.arbiterId(), next, task.draftAllowed(), task.publisherId(),
                            task.publishedAt(), reason, task.workflow());
                    LocalDateTime now = LocalDateTime.now();
                    taskRepository.update(taskId, changes, ctx.user().accountId(), now);
                    taskRepository.updateStatus(taskId, next, ctx.user().accountId(), now);
                    return AppResult.ok(null, ACTIONS.resolve(next, IdentityType.TASK_MANAGER));
                });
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
                    TaskStatus next = taskRule.nextStatus(
                            task.status(), TaskRule.TaskAction.REOPEN);
                    if (next == null) {
                        return AppResult.fail("当前状态不能重开");
                    }
                    String documentId = documentAdapter.toDocumentId(task.documentIds());
                    LocalDateTime now = LocalDateTime.now();
                    TaskRound oldRound = selectRound(taskId, documentId,
                            command != null ? command.round() : null);
                    int sequence = 1;
                    RoundType type = RoundType.CUTTING;
                    if (oldRound != null) {
                        taskRepository.closeRound(oldRound.roundId(), now);
                        sequence = oldRound.sequence() + 1;
                        type = oldRound.type();
                    }
                    taskRepository.saveRound(new TaskRound(null, taskId, documentId, type,
                            sequence, ROUND_OPEN, now, null));
                    taskRepository.updateStatus(taskId, next, ctx.user().accountId(), now);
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
                    .map(this::toListItem)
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
            String arbiter = displayName(assignment != null
                    ? assignment.arbiterId() : task.arbiterId());
            String publisher = accountRepository.findById(task.publisherId())
                    .map(Account::name).orElse(task.publisherId());
            TaskDetailView view = new TaskDetailView(task.taskId(), task.name(),
                    task.description(), formatTime(task.deadline()), task.guideVersion(),
                    documentAdapter.toDocumentId(task.documentIds()), annotators, arbiter,
                    task.status(), publisher, formatTime(task.publishedAt()),
                    task.withdrawReason(), task.annotatorIds(), task.workflow());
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
            List<String> annotatorIds = assignment != null
                    ? assignment.annotatorIds() : task.annotatorIds();
            if (annotatorIds == null) {
                annotatorIds = List.of();
            }
            List<Submission> submissions = progressRound(task)
                    .map(round -> annotationRepository.findSubmissionsByRound(
                            round.roundId(), null))
                    .orElseGet(List::of);
            Map<String, Submission> latest = latestSubmissions(submissions);
            TaskProgress progress = taskRepository.findProgress(taskId);
            if (progress == null) {
                int due = annotatorIds.size();
                int submittedCount = latest.size();
                progress = new TaskProgress(due, submittedCount,
                        Math.max(0, due - submittedCount), 0, 0, 0.0);
            }
            List<AnnotatorProgress> annotators = new ArrayList<>();
            for (String annotatorId : annotatorIds) {
                String name = accountRepository.findById(annotatorId)
                        .map(Account::name).orElse(annotatorId);
                Submission submission = latest.get(annotatorId);
                String submittedAt = submission != null
                        ? formatTime(submission.submittedAt()) : null;
                annotators.add(new AnnotatorProgress(annotatorId, name,
                        submittedAt != null ? submittedAt : "",
                        submission != null ? SUBMITTED : NOT_SUBMITTED));
            }
            TaskProgressView view = new TaskProgressView(progress.expectedCount(),
                    progress.submittedCount(), progress.unsubmittedCount(),
                    progress.conflictCount(), progress.confirmedCount(), annotators);
            return AppResult.ok(view, ACTIONS.resolve(task.status(), ctx.user().identity()));
        });
    }

    private Optional<TaskRound> currentRound(AnnotationTask task) {
        String documentId = documentAdapter.toDocumentId(task.documentIds());
        if (documentId == null) {
            return Optional.empty();
        }
        for (RoundType type : roundOrder(task.status())) {
            Optional<TaskRound> round = taskRepository.findCurrentRound(
                    task.taskId(), documentId, type);
            if (round.isPresent()) {
                return round;
            }
        }
        return Optional.empty();
    }

    private Optional<TaskRound> progressRound(AnnotationTask task) {
        Optional<TaskRound> current = currentRound(task);
        if (current.isPresent()) {
            return current;
        }
        String documentId = documentAdapter.toDocumentId(task.documentIds());
        if (documentId == null) {
            return Optional.empty();
        }
        TaskRound latest = null;
        for (TaskRound item : taskRepository.findRounds(task.taskId(), documentId)) {
            if (latest == null || item.sequence() > latest.sequence()) {
                latest = item;
            }
        }
        return Optional.ofNullable(latest);
    }

    private static List<RoundType> roundOrder(TaskStatus status) {
        if (status != null
                && (status == TaskStatus.CUTTING_CONFIRMED
                || status == TaskStatus.STRUCTURED_PENDING
                || status == TaskStatus.CONFIRMED)) {
            return List.of(RoundType.STRUCTURED, RoundType.CUTTING);
        }
        return List.of(RoundType.CUTTING, RoundType.STRUCTURED);
    }

    private TaskRound selectRound(String taskId, String documentId, Integer round) {
        List<TaskRound> rounds = taskRepository.findRounds(taskId, documentId);
        if (round != null) {
            for (TaskRound item : rounds) {
                if (item.sequence() == round) {
                    return item;
                }
            }
        }
        TaskRound current = null;
        for (TaskRound item : rounds) {
            if (current == null || item.sequence() > current.sequence()) {
                current = item;
            }
        }
        return current;
    }

    /** 草稿调整切分要求后，保证首轮类型与流程配置一致。 */
    private void refreshFirstRound(String taskId, List<String> documentIds,
                                   TaskWorkflow workflow, LocalDateTime now) {
        String documentId = documentAdapter.toDocumentId(documentIds);
        if (documentId == null) {
            return;
        }
        RoundType expected = workflow.cuttingRequired() ? RoundType.CUTTING : RoundType.STRUCTURED;
        List<TaskRound> rounds = taskRepository.findRounds(taskId, documentId);
        boolean openExpected = rounds.stream()
                .anyMatch(round -> round.type() == expected && round.closedAt() == null);
        if (openExpected) {
            return;
        }
        int sequence = rounds.stream()
                .filter(round -> round.type() == expected)
                .mapToInt(TaskRound::sequence)
                .max()
                .orElse(0) + 1;
        for (TaskRound round : rounds) {
            if (round.closedAt() == null) {
                taskRepository.closeRound(round.roundId(), now);
            }
        }
        taskRepository.saveRound(new TaskRound(null, taskId, documentId, expected,
                sequence, ROUND_OPEN, now, null));
    }

    private Map<String, Submission> latestSubmissions(List<Submission> submissions) {
        Map<String, Submission> latest = new HashMap<>();
        for (Submission submission : submissions) {
            Submission existing = latest.get(submission.annotatorId());
            if (existing == null || isAfter(submission.submittedAt(), existing.submittedAt())) {
                latest.put(submission.annotatorId(), submission);
            }
        }
        return latest;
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
        return account.accountId().equals(task.arbiterId());
    }

    private TaskListItem toListItem(AnnotationTask task) {
        return new TaskListItem(task.taskId(), task.name(), task.guideVersion(),
                formatTime(task.deadline()), task.status(), task.system() == SystemType.TEACHING,
                displayNames(task.annotatorIds()), displayName(task.arbiterId()),
                documentAdapter.toDocumentId(task.documentIds()), task.annotatorIds(),
                task.workflow());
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

    private static int normalizePage(int page) {
        return page > 0 ? page : 1;
    }

    private static int normalizeSize(int size) {
        return size > 0 ? size : 20;
    }
}
