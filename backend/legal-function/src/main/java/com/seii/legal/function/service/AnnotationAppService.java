package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Draft;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.annotation.LoadAnnotationView;
import com.seii.legal.function.dto.annotation.SaveDraftCommand;
import com.seii.legal.function.dto.annotation.SaveDraftView;
import com.seii.legal.function.dto.annotation.SubmitCommand;
import com.seii.legal.function.dto.annotation.SubmitView;
import com.seii.legal.function.support.AllowedActionResolver;
import com.seii.legal.function.support.AnnotationPayloadAdapter;
import com.seii.legal.function.support.AnnotationPayloadAdapter.AnnotationContent;
import com.seii.legal.function.support.AnnotationVersionChainBuilder;
import com.seii.legal.function.support.AnnotationVersionChainBuilder.DiagramTemplate;
import com.seii.legal.function.support.AnnotationVersionChainBuilder.Snapshot;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.AuthActionTemplate.AuthContext;
import com.seii.legal.function.support.FieldLimits;
import com.seii.legal.function.support.RoundPolicy;
import com.seii.legal.rule.annotation.DiagramRule;
import com.seii.legal.rule.annotation.ElementRule;
import com.seii.legal.rule.annotation.RelationRule;
import com.seii.legal.rule.annotation.SegmentationRule;
import com.seii.legal.rule.task.TaskRule;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class AnnotationAppService {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String SESSION_EXPIRED = "登录已失效，请重新登录";
    private static final String ACCOUNT_MISSING = "账号不存在";
    private static final String ANNOTATOR_FORBIDDEN = "只有本任务标注员可以标注";
    private static final String TASK_NOT_PUBLISHED = "任务尚未发布";
    private static final Set<String> INDIVIDUAL_PROPOSITION_TYPES = Set.of("SF", "SM", "SM-C");
    private static final Set<String> GENERAL_PROPOSITION_TYPES = Set.of(
            "GF", "GM", "GM-L", "GM-I", "GM-U", "GM-M", "GM-O");
    private static final AllowedActionResolver ACTIONS = new AllowedActionResolver();

    private final AuthActionTemplate authTemplate;
    private final TaskRepository taskRepository;
    private final AnnotationRepository annotationRepository;
    private final DocumentRepository documentRepository;
    private final RoundPolicy roundPolicy;
    private final TaskRule taskRule;
    private final SegmentationRule segmentationRule;
    private final ElementRule elementRule;
    private final RelationRule relationRule;
    private final DiagramRule diagramRule;
    private final AnnotationPayloadAdapter payloadAdapter;

    public AnnotationAppService(
            AuthActionTemplate authTemplate,
            TaskRepository taskRepository,
            AnnotationRepository annotationRepository,
            DocumentRepository documentRepository,
            RoundPolicy roundPolicy,
            TaskRule taskRule,
            SegmentationRule segmentationRule,
            ElementRule elementRule,
            RelationRule relationRule,
            DiagramRule diagramRule,
            AnnotationPayloadAdapter payloadAdapter) {
        this.authTemplate = authTemplate;
        this.taskRepository = taskRepository;
        this.annotationRepository = annotationRepository;
        this.documentRepository = documentRepository;
        this.roundPolicy = roundPolicy;
        this.taskRule = taskRule;
        this.segmentationRule = segmentationRule;
        this.elementRule = elementRule;
        this.relationRule = relationRule;
        this.diagramRule = diagramRule;
        this.payloadAdapter = payloadAdapter;
    }

    @Transactional(readOnly = true)
    public AppResult<LoadAnnotationView> load(String credential, String taskId, String documentId) {
        if (taskId == null || taskId.isBlank()) {
            return AppResult.fail("任务不存在");
        }
        return authenticatedForRead(credential, taskId, ctx -> {
                    AnnotationTask task = taskRepository.findById(taskId).orElse(null);
                    if (task == null) {
                        return AppResult.fail("任务不存在");
                    }
                    if (task.status() == TaskStatus.DRAFT) {
                        return AppResult.fail("任务尚未发布，不能进行标注");
                    }
                    String accountId = ctx.user().accountId();
                    boolean annotator = task.annotatorIds() != null
                            && task.annotatorIds().contains(accountId);
                    boolean arbiter = ctx.user().identity() == IdentityType.ARBITER
                            && (task.arbiterId() != null && task.arbiterId().equals(accountId)
                            || task.effectiveFinalReviewerId() != null
                                    && task.effectiveFinalReviewerId().equals(accountId));
                    // 任务创建者可以只读查看自己任务的标注与图示，便于核对最终产物。
                    boolean manager = ctx.user().identity() == IdentityType.TASK_MANAGER
                            && task.publisherId() != null
                            && task.publisherId().equals(accountId);
                    // 系统管理员可只读查看图示审查，便于排查与验收。
                    boolean admin = ctx.user().identity() == IdentityType.ADMIN;
                    if (!annotator && !arbiter && !manager && !admin) {
                        return AppResult.fail(ANNOTATOR_FORBIDDEN);
                    }
                    if (task.status() == TaskStatus.DRAFT) {
                        return AppResult.fail(TASK_NOT_PUBLISHED);
                    }
                    Optional<TaskRound> round = roundPolicy.currentRound(
                            taskRepository, task, documentId);
                    Optional<Draft> draft = annotator
                            ? annotationRepository.findDraft(taskId, documentId, accountId)
                            : Optional.empty();
                    // 仲裁员读取本轮所有标注员的最新提交，用于图示审查
                    List<Submission> submissions = round
                            .map(value -> annotationRepository.findSubmissionsByRound(
                                    value.roundId(), annotator ? accountId : null))
                            .orElse(List.of());
                    Submission submission = submissions.isEmpty()
                            ? null : submissions.get(submissions.size() - 1);

                    AnnotationContent content;
                    if (submission != null) {
                        content = payloadAdapter.fromStorageJson(submission.content());
                    } else {
                        AnnotationContent fromDraft = draft
                                .map(value -> payloadAdapter.fromDraftJson(value.cutJson(),
                                        value.elementsJson(), value.relationsJson(),
                                        value.diagramJson()))
                                .orElse(null);
                        AnnotationContent seeded = fromDraft == null
                                ? structuredSeed(task, round.orElse(null), documentId) : null;
                        content = fromDraft != null ? fromDraft
                                : (seeded != null ? seeded : payloadAdapter.empty());
                    }
                    String roundName = round.map(value -> value.type().name()).orElse(null);
                    String diagramAnnotatorId = submission != null
                            ? submission.annotatorId() : (annotator ? accountId : null);
                    String diagramId = round.map(value -> annotationRepository.findDiagramByRound(
                                    value.roundId(), diagramAnnotatorId)
                            .map(Diagram::diagramId).orElse(null))
                            .orElse(null);
                    return AppResult.ok(new LoadAnnotationView(
                            content, submission != null, roundName, diagramId),
                            submission != null ? java.util.List.of()
                                    : ACTIONS.resolve(task.status(), ctx.user().identity()));
                });
    }

    @Transactional
    public AppResult<SaveDraftView> saveDraft(String credential, SaveDraftCommand command) {
        if (command.taskId() == null || command.taskId().isBlank()) {
            return AppResult.fail("任务不存在");
        }
        return authenticated(credential, command.taskId(), ctx -> {
                    AnnotationTask task = taskRepository.findById(command.taskId())
                            .orElse(null);
                    if (task == null) {
                        return AppResult.fail("任务不存在");
                    }
                    if (task.status() == TaskStatus.DRAFT) {
                        return AppResult.fail("任务尚未发布，不能保存草稿");
                    }
                    String accountId = ctx.user().accountId();
                    if (task.annotatorIds() == null
                            || !task.annotatorIds().contains(accountId)) {
                        return AppResult.fail(ANNOTATOR_FORBIDDEN);
                    }
                    if (task.status() == TaskStatus.DRAFT) {
                        return AppResult.fail(TASK_NOT_PUBLISHED);
                    }
                    Optional<TaskRound> round = roundPolicy.currentRound(
                            taskRepository, task, command.documentId());
                    if (round.isEmpty()) {
                        return AppResult.fail("当前轮次不存在");
                    }
                    TaskRound current = round.get();
                    List<Submission> existing = annotationRepository.findSubmissionsByRound(
                            current.roundId(), accountId);
                    boolean hasActiveSubmission = existing.stream()
                            .anyMatch(submission -> submission.status() != SubmissionStatus.RETURNED);
                    if (hasActiveSubmission) {
                        return AppResult.fail("本轮已经提交");
                    }
                    // 与 submit 保持一致：只有当前任务状态允许提交时才能写草稿，
                    // 避免撤回/已确认/汇总中的任务继续被修改。
                    if (taskRule.submitStatus(task.status(), current.type()) == null) {
                        return AppResult.fail("当前任务状态不能保存草稿");
                    }
                    LocalDateTime now = LocalDateTime.now();
                    if (!taskRule.canSubmit(task.deadline(), now)) {
                        return AppResult.fail("已过截止时间，不能保存草稿");
                    }
                    AnnotationContent content = payloadAdapter.merge(
                            command.content(),
                            new AnnotationContent(command.pieces(), command.segments(),
                                    command.relations(), command.diagram()));
                    List<String> draftLengthProblems = fieldLengthProblems(content);
                    if (!draftLengthProblems.isEmpty()) {
                        return AppResult.fail(String.join("；", draftLengthProblems));
                    }
                    Draft draft = new Draft(
                            command.taskId(),
                            command.documentId(),
                            accountId,
                            current.roundId(),
                            payloadAdapter.listToJson(content.pieces()),
                            payloadAdapter.listToJson(content.segments()),
                            payloadAdapter.listToJson(content.relations()),
                            payloadAdapter.listToJson(content.diagram()),
                            now);
                    annotationRepository.saveDraft(draft);
                    return AppResult.ok(new SaveDraftView(format(now)));
                });
    }

    @Transactional
    public AppResult<SubmitView> submit(String credential, SubmitCommand command) {
        if (command.taskId() == null || command.taskId().isBlank()) {
            return AppResult.fail("任务不存在");
        }
        return authenticated(credential, command.taskId(), ctx -> {
                    AnnotationTask task = taskRepository.findById(command.taskId())
                            .orElse(null);
                    if (task == null) {
                        return AppResult.fail("任务不存在");
                    }
                    String accountId = ctx.user().accountId();
                    if (task.annotatorIds() == null
                            || !task.annotatorIds().contains(accountId)) {
                        return AppResult.fail(ANNOTATOR_FORBIDDEN);
                    }
                    if (task.status() == TaskStatus.DRAFT) {
                        return AppResult.fail(TASK_NOT_PUBLISHED);
                    }
                    if (command.requestId() == null || command.requestId().isBlank()) {
                        return AppResult.fail("缺少请求标识");
                    }
                    Optional<TaskRound> round = command.round() != null
                            ? roundPolicy.openRound(taskRepository, command.taskId(),
                                    command.documentId(), command.round())
                            : roundPolicy.currentRound(
                                    taskRepository, task, command.documentId());
                    if (round.isEmpty()) {
                        return AppResult.fail("当前轮次不存在");
                    }
                    TaskRound current = round.get();
                    // 先锁轮次行，再判断/写入：两个人的提交必须串行，后提交者能看到前一条。
                    annotationRepository.lockRound(current.roundId());
                    LocalDateTime now = LocalDateTime.now();
                    if (!taskRule.canSubmit(task.deadline(), now)) {
                        return AppResult.fail("已过截止时间，不能提交");
                    }
                    if (taskRule.submitStatus(task.status(), current.type()) == null) {
                        return AppResult.fail("当前任务状态不能提交");
                    }
                    AnnotationContent content = payloadAdapter.merge(
                            command.content(),
                            new AnnotationContent(command.pieces(), command.segments(),
                                    command.relations(), command.diagram()));
                    Snapshot snapshot = AnnotationVersionChainBuilder.build(content, payloadAdapter);
                    if (current.type() == RoundType.CUTTING) {
                        boolean annotated = snapshot.elements().stream()
                                .anyMatch(element -> element != null && !isBlank(element.typeCode()));
                        if (annotated || !snapshot.relations().isEmpty() || !snapshot.diagramEmpty()) {
                            return AppResult.fail("切分轮只能提交切分线和段落，不能提交要素/关系/图示");
                        }
                    }
                    if (current.type() != RoundType.CUTTING && snapshot.diagramEmpty()) {
                        return AppResult.fail("图示内容为空，请重新生成");
                    }
                    boolean cuttingRequired = task.workflow() == null
                            || task.workflow().cuttingRequired();
                    if (current.type() == RoundType.STRUCTURED) {
                        // 重开后的结构化轮沿用上一轮统一切分（FR-TASK-10：重开标注轮不影响统一切分）。
                        CutVersion unified = findSeedCut(task, current, command.documentId());
                        if (cuttingRequired) {
                            boolean hasUnifiedSegments = unified != null
                                    && unified.cutPoints() != null
                                    && (!unified.cutPoints().isEmpty()
                                    || (unified.paragraphIds() != null
                                    && !unified.paragraphIds().isEmpty()));
                            if (!hasUnifiedSegments) {
                                return AppResult.fail("统一切分尚未生成，请等待仲裁完成");
                            }
                            if (!unified.cutPoints().equals(snapshot.cutPoints())) {
                                return AppResult.fail("标注必须使用统一切分，不能修改切分");
                            }
                        } else if (unified != null && unified.cutPoints() != null
                                && !unified.cutPoints().equals(snapshot.cutPoints())) {
                            return AppResult.fail("标注必须使用统一切分，不能修改切分");
                        }
                    }
                    // 幂等重放：同一 requestId 不再重复生成 cut/element/relation/diagram 版本。
                    Optional<Submission> replay = annotationRepository
                            .findSubmissionByRequest(accountId, command.requestId());
                    if (replay.isPresent()) {
                        Submission previous = replay.get();
                        String storage = payloadAdapter.toStorageJson(content, null);
                        if (!current.roundId().equals(previous.roundId())
                                || !storage.equals(previous.content())
                                || !java.util.Objects.equals(task.guideVersion(), previous.guideVersion())) {
                            return AppResult.fail("提交标识重复但内容不一致，请刷新后重试");
                        }
                        return AppResult.ok(new SubmitView(
                                previous.submissionId(), format(previous.submittedAt()),
                                null, null, null, null), List.of("查看已提交"));
                    }
                    List<String> textProblems = segmentTextProblems(
                            content, documentText(command.documentId()));
                    if (!textProblems.isEmpty()) {
                        return AppResult.fail(String.join("；", textProblems));
                    }
                    List<String> lengthProblems = fieldLengthProblems(content);
                    if (!lengthProblems.isEmpty()) {
                        return AppResult.fail(String.join("；", lengthProblems));
                    }
                    List<String> unfinished = unfinished(current, content, snapshot);
                    if (!unfinished.isEmpty()) {
                        return AppResult.fail("未完成项：" + String.join("；", unfinished));
                    }
                    Submission submission = new Submission(
                            null,
                            command.taskId(),
                            command.documentId(),
                            current.type(),
                            current.roundId(),
                            accountId,
                            now,
                            task.guideVersion(),
                            payloadAdapter.toStorageJson(content, null),
                            SubmissionStatus.SUBMITTED,
                            null);
                    String submissionId;
                    String cutVersionId;
                    String elementVersionId = null;
                    String relationVersionId = null;
                    String diagramId = null;
                    try {
                        cutVersionId = annotationRepository.saveCutVersion(new CutVersion(
                                null, command.taskId(), command.documentId(), accountId,
                                current.type(), current.roundId(),
                                snapshot.cutPoints(), snapshot.paragraphIds(), now));
                        if (current.type() != RoundType.CUTTING) {
                            elementVersionId = annotationRepository.saveElements(
                                    cutVersionId, snapshot.elements());
                            relationVersionId = annotationRepository.saveRelations(
                                    elementVersionId, snapshot.relations());
                            DiagramTemplate template = snapshot.diagram();
                            diagramId = annotationRepository.saveDiagram(new Diagram(
                                    null, relationVersionId, template.nodes(), template.edges(),
                                    template.layout(), 1, null, accountId, now,
                                    current.roundId(), "ANNOTATOR", false));
                        }
                        // 提交记录最后写：版本链任何一步失败都整体回滚，不能留下“已提交但无版本链”的记录。
                        submissionId = annotationRepository.saveSubmission(
                                submission, command.requestId());
                    } catch (DataConflictException e) {
                        if (TransactionSynchronizationManager.isActualTransactionActive()) {
                            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                        }
                        return AppResult.fail(e.getMessage());
                    }
                    annotationRepository.deleteDraftByRound(current.roundId(), accountId);
                    advanceIfAllSubmitted(task, current, accountId, now);
                    return AppResult.ok(new SubmitView(submissionId, format(now), cutVersionId,
                            elementVersionId, relationVersionId, diagramId));
                });
    }

    /**
     * 当前轮次的所有文书、所有标注员都提交后，推进任务状态。
     * 任一文书或标注员未提交时保持现状，避免提前进入下一轮。
     */
    private void advanceIfAllSubmitted(
            AnnotationTask task, TaskRound current, String operatorId, LocalDateTime now) {
        List<String> annotatorIds = task.annotatorIds();
        if (annotatorIds == null || annotatorIds.isEmpty()) {
            return;
        }
        List<String> documentIds = task.documentId() == null || task.documentId().isBlank()
                ? List.of(current.documentId()) : List.of(task.documentId());
        for (String documentId : documentIds) {
            if (documentId == null || documentId.isBlank()) {
                return;
            }
            Optional<TaskRound> round = roundPolicy.openRound(
                    taskRepository, task.taskId(), documentId, current.type());
            if (round.isEmpty()) {
                return;
            }
            for (String annotatorId : annotatorIds) {
                if (annotatorId == null || annotatorId.isBlank()) {
                    return;
                }
                if (!roundPolicy.hasActiveSubmission(
                        annotationRepository, round.get().roundId(), annotatorId)) {
                    return;
                }
            }
        }
        TaskStatus next = taskRule.submitStatus(task.status(), current.type());
        if (next != null) {
            taskRepository.updateStatus(task.taskId(), next, operatorId, now);
        }
    }

    private <T> AppResult<T> authenticated(
            String credential,
            String taskId,
            Function<AuthContext, AppResult<T>> action) {
        try {
            return authTemplate.execute(credential, Set.of(IdentityType.ANNOTATOR),
                    taskId, null, ANNOTATOR_FORBIDDEN, action);
        } catch (AuthException e) {
            return AppResult.fail(e.getMessage());
        }
    }

    private <T> AppResult<T> authenticatedForRead(
            String credential,
            String taskId,
            Function<AuthContext, AppResult<T>> action) {
        try {
            return authTemplate.execute(credential,
                    Set.of(IdentityType.ANNOTATOR, IdentityType.ARBITER, IdentityType.TASK_MANAGER, IdentityType.ADMIN),
                    taskId, null, ANNOTATOR_FORBIDDEN, action);
        } catch (AuthException e) {
            return AppResult.fail(e.getMessage());
        }
    }

    /**
     * 结构化轮没有提交/草稿时，用统一切分合成一份只读起点：
     * 标注员只填要素、关系、图示，不再重新切分。
     */
    private AnnotationContent structuredSeed(AnnotationTask task, TaskRound current, String documentId) {
        if (task == null || current == null || current.type() != RoundType.STRUCTURED) {
            return null;
        }
        CutVersion cut = findSeedCut(task, current, documentId);
        if (cut != null) {
            List<Map<String, Object>> segments = segmentsFromCut(cut, documentId);
            if (!segments.isEmpty()) {
                return new AnnotationContent(List.of(), segments, List.of(), List.of());
            }
        }
        if (task.workflow() != null && !task.workflow().cuttingRequired()) {
            List<Map<String, Object>> direct = defaultStructuredSegments(documentText(documentId));
            if (!direct.isEmpty()) {
                return new AnnotationContent(List.of(), direct, List.of(), List.of());
            }
        }
        return null;
    }

    /**
     * 免切分流程（DIRECT_STRUCTURED）没有切分轮与仲裁统一切分时，按句末标点或换行合成确定性初始段落。
     */
    private static List<Map<String, Object>> defaultStructuredSegments(String rawText) {
        if (isBlank(rawText)) {
            return List.of();
        }
        String text = rawText.replace("\r\n", "\n").replace('\r', '\n');
        Set<Character> sentenceEnds = Set.of('。', '！', '？', '；', '!', '?', ';', '…');
        Set<Character> closers = Set.of('”', '’', '」', '』', '）', ')', '】', '》', '"', '\'');
        List<Map<String, Object>> segments = new ArrayList<>();
        int segStart = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\n') {
                appendSeedSegment(segments, text, segStart, i);
                segStart = i + 1;
                continue;
            }
            if (!sentenceEnds.contains(ch)) {
                continue;
            }
            while (i + 1 < text.length() && sentenceEnds.contains(text.charAt(i + 1))) {
                i++;
            }
            while (i + 1 < text.length() && closers.contains(text.charAt(i + 1))) {
                i++;
            }
            appendSeedSegment(segments, text, segStart, i + 1);
            segStart = i + 1;
        }
        if (segStart < text.length()) {
            appendSeedSegment(segments, text, segStart, text.length());
        }
        return segments;
    }

    private static void appendSeedSegment(
            List<Map<String, Object>> target, String source, int from, int to) {
        int start = from;
        int end = to;
        while (start < end && Character.isWhitespace(source.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(source.charAt(end - 1))) {
            end--;
        }
        if (end <= start) {
            return;
        }
        String id = "P" + (target.size() + 1);
        target.add(Map.of(
                "id", id,
                "text", source.substring(start, end),
                "start", start,
                "end", end,
                "type", ""));
    }

    private CutVersion findSeedCut(AnnotationTask task, TaskRound current, String documentId) {
        Optional<CutVersion> direct = annotationRepository.findCutVersionByRound(current.roundId(), null);
        if (direct.isPresent()) {
            return direct.get();
        }
        // 重开后的新结构化轮没有自己的 cut_version，回退到最近一次结构化轮或切分轮。
        for (RoundType type : List.of(RoundType.STRUCTURED, RoundType.CUTTING)) {
            List<TaskRound> rounds = new ArrayList<>(taskRepository.findRounds(task.taskId(), documentId));
            rounds.sort((left, right) -> Integer.compare(right.sequence(), left.sequence()));
            for (TaskRound round : rounds) {
                if (round.type() != type || round.roundId().equals(current.roundId())) {
                    continue;
                }
                Optional<CutVersion> cut = annotationRepository.findCutVersionByRound(round.roundId(), null);
                if (cut.isPresent()) {
                    return cut.get();
                }
            }
        }
        return null;
    }

    private List<Map<String, Object>> segmentsFromCut(CutVersion cut, String documentId) {
        String text = documentText(documentId);
        if (cut == null || cut.cutPoints() == null || cut.cutPoints().isEmpty() || text.isBlank()) {
            return List.of();
        }
        List<String> points = cut.cutPoints();
        List<String> ids = cut.paragraphIds() == null ? List.of() : cut.paragraphIds();
        List<Map<String, Object>> segments = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < points.size(); i++) {
            int end = cutOffset(points.get(i), text.length());
            if (end <= start) {
                continue;
            }
            String id = i < ids.size() && !isBlank(ids.get(i)) ? ids.get(i) : "P" + (segments.size() + 1);
            segments.add(Map.of(
                    "id", id,
                    "text", text.substring(start, end),
                    "start", start,
                    "end", end,
                    "type", ""));
            start = end;
        }
        if (start < text.length()) {
            String id = ids.size() > segments.size() && !isBlank(ids.get(segments.size()))
                    ? ids.get(segments.size()) : "P" + (segments.size() + 1);
            segments.add(Map.of(
                    "id", id,
                    "text", text.substring(start),
                    "start", start,
                    "end", text.length(),
                    "type", ""));
        }
        return segments;
    }

    private String documentText(String documentId) {
        if (documentRepository == null || isBlank(documentId)) {
            return "";
        }
        return documentRepository.findById(documentId)
                .map(document -> firstNonBlank(document.reasonText(), document.content()))
                .orElse("");
    }

    private static String firstNonBlank(String first, String second) {
        return !isBlank(first) ? first : (second == null ? "" : second);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static int cutOffset(String value, int max) {
        if (isBlank(value)) {
            return max;
        }
        String raw = value.contains(":") ? value.substring(value.indexOf(':') + 1) : value;
        try {
            return Math.max(0, Math.min(max, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException ignored) {
            return max;
        }
    }

    private List<String> unfinished(TaskRound round, AnnotationContent content, Snapshot snapshot) {        List<String> problems = new ArrayList<>();
        List<String> blankSegments = new ArrayList<>();
        for (Map<String, Object> segment : content.segments()) {
            if (stringOf(segment.get("text")).isBlank()) {
                String id = stringOf(segment.get("id"));
                blankSegments.add(id.isBlank() ? "未编号段落" : id);
            }
        }
        if (!blankSegments.isEmpty()) {
            problems.add("存在空段落：" + String.join(",", blankSegments));
            return problems;
        }
        if (content.segments().isEmpty()) {
            problems.add(round.type() == RoundType.CUTTING ? "尚未切分" : "尚未生成标注段落");
            return problems;
        }
        if (round.type() == RoundType.CUTTING) {
            List<Integer> uncut = segmentationRule.findUncut(cutPoints(content), textOf(content));
            if (uncut != null && !uncut.isEmpty()) {
                problems.add("存在未切分位置");
            }
            return problems;
        }
        List<Element> elements = snapshot.elements();
        List<String> unassigned = elementRule.findUnassigned(elements);
        if (unassigned != null && !unassigned.isEmpty()) {
            problems.add("存在未分配要素：" + String.join(",", unassigned));
        }
        List<Relation> relations = snapshot.relations();
        for (Relation relation : relations) {
            List<String> members = relation.elementIds();
            String type = relation.type() == null ? "" : relation.type().trim();
            if (members != null && members.size() >= 2
                    && List.of("S", "A", "M").contains(type)
                    && members.get(0) != null && members.get(0).equals(members.get(1))) {
                problems.add("关系不能引用同一个段落：" + relation.relationId());
            }
        }
        Map<String, Element> elementsById = new HashMap<>();
        for (Element element : elements) {
            if (element != null && element.elementId() != null) {
                elementsById.put(element.elementId(), element);
            }
        }
        relationStructureProblems(relations, elementsById, problems);
        List<String> propositionIds = elements.stream()
                .filter(Element::proposition)
                .map(Element::elementId)
                .toList();
        List<String> isolated = relationRule.findIsolated(relations, propositionIds);
        if (isolated != null && !isolated.isEmpty()) {
            problems.add("存在孤立命题：" + String.join(",", isolated));
        }
        DiagramTemplate template = snapshot.diagram();
        Diagram diagram = new Diagram(null, null, template.nodes(), template.edges(),
                template.layout(), 1, null, null, null);
        List<String> diagramErrors = diagramRule.checkConsistency(diagram, relations);
        if (diagramErrors != null && !diagramErrors.isEmpty()) {
            problems.add("图示不一致：" + String.join("；", diagramErrors));
        }
        return problems;
    }

    /**
     * FR-REL-01/08/09：关系操作数个数、嵌套类型和括号层级必须与指南一致。
     * 表达式存在时按表达式校验；结构化关系同时按成员关系校验，避免前端绕过表达式。
     */
    private void relationStructureProblems(
            List<Relation> relations, Map<String, Element> elementsById, List<String> problems) {
        if (relations == null || relations.isEmpty()) {
            return;
        }
        Map<String, Relation> byId = new java.util.LinkedHashMap<>();
        for (Relation relation : relations) {
            if (relation != null && relation.relationId() != null && !relation.relationId().isBlank()) {
                byId.put(relation.relationId(), relation);
            }
        }
        Set<String> allowedTypes = Set.of("S", "J", "M", "I", "A");
        for (Relation relation : relations) {
            if (relation == null) {
                continue;
            }
            String id = relation.relationId() == null || relation.relationId().isBlank()
                    ? "未编号关系" : relation.relationId();
            String type = relation.type() == null ? "" : relation.type().trim().toUpperCase();
            List<String> members = relation.elementIds() == null ? List.of() : relation.elementIds();
            if (!allowedTypes.contains(type)) {
                addProblem(problems, "未知关系类型：" + (type.isEmpty() ? "空" : type) + "（" + id + "）");
                continue;
            }
            int size = members.size();
            if (("S".equals(type) || "M".equals(type) || "A".equals(type)) && size != 2) {
                addProblem(problems, "关系 " + type + " 需要 2 个操作数：" + id);
            }
            if (("J".equals(type) || "I".equals(type)) && size < 2) {
                addProblem(problems, "关系 " + type + " 至少需要 2 个操作数：" + id);
            }
            if ("M".equals(type) && size == 2
                    && !byId.containsKey(members.get(0)) && !byId.containsKey(members.get(1))) {
                Element left = elementsById.get(members.get(0));
                Element right = elementsById.get(members.get(1));
                if (left != null && right != null
                        && (!INDIVIDUAL_PROPOSITION_TYPES.contains(typeCodeOf(left))
                        || !GENERAL_PROPOSITION_TYPES.contains(typeCodeOf(right)))) {
                    addProblem(problems, "匹配关系 M 需要连接“个别判断 → 一般判断”：" + id);
                }
            }
            for (int index = 0; index < members.size(); index++) {
                String member = members.get(index);
                Relation child = member == null || member.equals(relation.relationId())
                        ? null : byId.get(member);
                if (child == null) {
                    continue;
                }
                String childType = child.type() == null ? "" : child.type().trim().toUpperCase();
                boolean nestedAllowed = switch (type) {
                    case "S" -> List.of("J", "M").contains(childType);
                    case "M" -> "J".equals(childType);
                    case "J" -> "M".equals(childType);
                    case "I" -> false;
                    case "A" -> index == 1 && "S".equals(childType);
                    default -> false;
                };
                if (!nestedAllowed) {
                    addProblem(problems, "关系 " + type + " 不能嵌套 "
                            + (childType.isEmpty() ? "未知类型" : childType) + "：" + id);
                }
                if ("A".equals(type) && index == 0) {
                    addProblem(problems, "关系 A 的第一个操作数必须是命题：" + id);
                }
            }
            String formal = relation.formalExpression();
            if (formal != null && !formal.isBlank() && !relationRule.isValidNesting(formal)) {
                addProblem(problems, "括号层级与逻辑层级不一致：" + formal);
            }
        }
    }

    private static String typeCodeOf(Element element) {
        return element == null || element.typeCode() == null
                ? "" : element.typeCode().trim().toUpperCase();
    }

    private static void addProblem(List<String> problems, String problem) {
        if (!problems.contains(problem)) {
            problems.add(problem);
        }
    }

    private static String textOf(AnnotationContent content) {
        StringBuilder text = new StringBuilder();
        for (Map<String, Object> piece : content.pieces()) {
            text.append(stringOf(piece.get("text")));
        }
        if (text.isEmpty()) {
            for (Map<String, Object> segment : content.segments()) {
                text.append(stringOf(segment.get("text")));
            }
        }
        return text.toString();
    }

    /** 切分理由与要素/标注理由长度必须与前端提交限制一致。 */
    private static List<String> fieldLengthProblems(AnnotationContent content) {
        List<String> problems = new ArrayList<>();
        if (content == null) {
            return problems;
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        if (content.segments() != null) rows.addAll(content.segments());
        if (content.pieces() != null) rows.addAll(content.pieces());
        for (Map<String, Object> row : rows) {
            if (row == null) continue;
            String id = stringOf(row.get("id"));
            String label = id.isBlank() ? "未编号段落" : id;
            String cutReason = stringOf(row.get("cutReason")).trim();
            if (cutReason.length() > FieldLimits.CUT_REASON) {
                addProblem(problems, "切分理由不能超过 " + FieldLimits.CUT_REASON + " 个字符：" + label);
            }
            String reason = stringOf(row.get("reason")).trim();
            if (reason.length() > FieldLimits.ELEMENT_REASON) {
                addProblem(problems, "标注理由不能超过 " + FieldLimits.ELEMENT_REASON + " 个字符：" + label);
            }
        }
        return problems;
    }

    /** 段落正文必须与原文区间一致，防止前端篡改段落文字后提交。 */
    private static List<String> segmentTextProblems(AnnotationContent content, String documentText) {
        List<String> problems = new ArrayList<>();
        if (content == null || isBlank(documentText)) {
            return problems;
        }
        for (Map<String, Object> segment : content.segments()) {
            String id = stringOf(segment.get("id"));
            String text = stringOf(segment.get("text"));
            int start = intOf(segment.get("start"), -1);
            int end = intOf(segment.get("end"), -1);
            if (start < 0 || end <= start || end > documentText.length()) {
                continue;
            }
            if (!documentText.substring(start, end).equals(text)) {
                problems.add("段落文本与原文不一致：" + (id.isBlank() ? "未编号段落" : id));
            }
        }
        return problems;
    }

    private static int intOf(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static List<Integer> cutPoints(AnnotationContent content) {
        List<Integer> points = new ArrayList<>();
        int offset = 0;
        for (int index = 0; index < content.segments().size() - 1; index++) {
            offset += stringOf(content.segments().get(index).get("text")).length();
            points.add(offset);
        }
        return points;
    }

    private static String stringOf(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String format(LocalDateTime time) {
        return time.format(TIME_FORMAT);
    }
}
