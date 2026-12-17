package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.QuestionStatus;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.TaskPhase;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.DiagramReview;
import com.seii.legal.data.entity.DiffItem;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Draft;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.ExpertQuestion;
import com.seii.legal.data.entity.ExpertReply;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskChangeLog;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AdjudicationRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.adjudication.ConflictView;
import com.seii.legal.function.dto.adjudication.DecideCommand;
import com.seii.legal.function.dto.adjudication.DiagramError;
import com.seii.legal.function.dto.adjudication.DiagramReviewCommand;
import com.seii.legal.function.dto.adjudication.DiagramReviewView;
import com.seii.legal.function.dto.adjudication.DifferenceItemView;
import com.seii.legal.function.dto.adjudication.ExpertQuestionCommand;
import com.seii.legal.function.dto.adjudication.ExpertQuestionCreated;
import com.seii.legal.function.dto.adjudication.ExpertQuestionView;
import com.seii.legal.function.dto.adjudication.ExpertReplyCommand;
import com.seii.legal.function.dto.adjudication.DocumentReadinessView;
import com.seii.legal.function.dto.adjudication.FinalConfirmCommand;
import com.seii.legal.function.dto.adjudication.FinalConfirmTaskCommand;
import com.seii.legal.function.dto.adjudication.FinalContentView;
import com.seii.legal.function.dto.adjudication.FinalQuery;
import com.seii.legal.function.dto.adjudication.FinalReadinessView;
import com.seii.legal.function.dto.adjudication.FinalVersionView;
import com.seii.legal.function.dto.adjudication.UnifiedCutCommand;
import com.seii.legal.function.dto.adjudication.UnifiedCutView;
import com.seii.legal.function.dto.adjudication.AnnotatorSegment;
import com.seii.legal.function.dto.adjudication.AnnotatorSummary;
import com.seii.legal.function.dto.adjudication.IntervalConflict;
import com.seii.legal.function.dto.adjudication.IntervalConflictList;
import com.seii.legal.function.dto.adjudication.IntervalConflictQuery;
import com.seii.legal.function.dto.adjudication.PairAgreement;
import com.seii.legal.function.dto.adjudication.ResolvedDiagramView;
import com.seii.legal.function.dto.adjudication.ReturnToRoundCommand;
import com.seii.legal.function.dto.adjudication.RoundReturnCommand;
import com.seii.legal.function.dto.adjudication.RoundSubmitCommand;
import com.seii.legal.function.dto.adjudication.FinalResultView;
import com.seii.legal.function.dto.adjudication.SubmissionDiagramView;
import com.seii.legal.function.dto.adjudication.SaveArbiterDiagramCommand;
import com.seii.legal.function.event.DomainNotificationEvent;
import com.seii.legal.function.dto.adjudication.IntervalValue;
import com.seii.legal.function.dto.adjudication.SegmentView;
import com.seii.legal.function.support.AllowedActionResolver;
import com.seii.legal.function.support.AnnotationPayloadAdapter;
import com.seii.legal.function.support.AnnotationVersionChainBuilder;
import com.seii.legal.function.support.ConflictStatsProvider;
import com.seii.legal.function.support.AnnotationPayloadAdapter.AnnotationContent;
import com.seii.legal.function.support.ExpertQuestionDraftFactory;
import com.seii.legal.function.support.FieldLimits;
import com.seii.legal.function.support.FinalAnnotationComposer;
import com.seii.legal.function.support.ExpertQuestionReadModel;
import com.seii.legal.function.support.IntervalAnnotationExtractor;
import com.seii.legal.function.support.RoundPolicy;
import com.seii.legal.function.support.TaskStateResolver;
import com.seii.legal.function.support.TaskStateSnapshot;
import com.seii.legal.rule.adjudication.AdjudicationRule;
import com.seii.legal.rule.annotation.DiagramRule;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalBlock;
import com.seii.legal.rule.interval.IntervalCell;
import com.seii.legal.rule.interval.IntervalElement;
import com.seii.legal.rule.interval.IntervalPairAgreement;
import com.seii.legal.rule.interval.IntervalResult;
import com.seii.legal.rule.interval.IntervalRule;
import com.seii.legal.rule.notification.NotificationService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdjudicationAppService implements ConflictStatsProvider {

    private static final String ARBITER_FORBIDDEN = "只有本任务仲裁员可以裁定";
    private static final String FINAL_REVIEWER_FORBIDDEN = "只有本任务最终审查人可以执行图示审查或最终确认";
    private static final String EXPERT_FORBIDDEN = "只有领域专家可以回复问题";
    private static final String CONFIRMED_READONLY = "任务已确认，当前为只读状态";
    private static final String DIAGRAM_OUT_OF_SCOPE = "图示不属于当前任务或文书，无法审查";
    private static final String DIAGRAM_NOT_READY = "未生成可审查的图示";
    private static final String DUPLICATE_DECISION = "该冲突已经裁定";
    private static final String FINAL_VERSION_BLOCKER = "最终版本尚未生成";
    private static final AllowedActionResolver ACTIONS = new AllowedActionResolver();
    private static final Pattern TOKEN_FIELD = Pattern.compile(
            "(?:^|[,{])([A-Za-z_][A-Za-z0-9_]*)=([^,}]*)");

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final TaskRepository taskRepository;
    private final AnnotationRepository annotationRepository;
    private final AdjudicationRepository adjudicationRepository;
    private final DocumentRepository documentRepository;
    private final IdentityRule identityRule;
    private final AdjudicationRule adjudicationRule;
    private final DiagramRule diagramRule;
    private final AnnotationPayloadAdapter payloadAdapter;
    private final FinalAnnotationComposer finalAnnotationComposer;
    private final IntervalRule intervalRule;
    private final NotificationService notificationService;
    private final RoundPolicy roundPolicy;
    private final TaskLifecycleService taskLifecycleService;
    private final TaskStateResolver stateResolver;
    private final ExpertQuestionReadModel expertQuestionReadModel;
    private final ExpertQuestionDraftFactory expertQuestionDraftFactory;
    private final ApplicationEventPublisher eventPublisher;

    public AdjudicationAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            TaskRepository taskRepository,
            AnnotationRepository annotationRepository,
            AdjudicationRepository adjudicationRepository,
            DocumentRepository documentRepository,
            IdentityRule identityRule,
            AdjudicationRule adjudicationRule,
            DiagramRule diagramRule,
            AnnotationPayloadAdapter payloadAdapter,
            FinalAnnotationComposer finalAnnotationComposer,
            IntervalRule intervalRule,
            NotificationService notificationService,
            RoundPolicy roundPolicy,
            TaskLifecycleService taskLifecycleService,
            TaskStateResolver stateResolver,
            ExpertQuestionReadModel expertQuestionReadModel,
            ExpertQuestionDraftFactory expertQuestionDraftFactory,
            ApplicationEventPublisher eventPublisher) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.taskRepository = taskRepository;
        this.annotationRepository = annotationRepository;
        this.adjudicationRepository = adjudicationRepository;
        this.documentRepository = documentRepository;
        this.identityRule = identityRule;
        this.adjudicationRule = adjudicationRule;
        this.diagramRule = diagramRule;
        this.payloadAdapter = payloadAdapter;
        this.finalAnnotationComposer = finalAnnotationComposer;
        this.intervalRule = intervalRule;
        this.notificationService = notificationService;
        this.roundPolicy = roundPolicy;
        this.taskLifecycleService = taskLifecycleService;
        this.stateResolver = stateResolver;
        this.expertQuestionReadModel = expertQuestionReadModel;
        this.expertQuestionDraftFactory = expertQuestionDraftFactory;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public AppResult<IntervalConflictList> intervalConflicts(
            String credential, IntervalConflictQuery query) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        TaskAccess access = arbiterTask(query.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        TaskRound round = currentRound(access.task(), query.documentId(), query.round());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        if (!inArbitrationStage(access.task().status())) {
            return AppResult.fail("任务尚未进入裁定阶段");
        }
        List<Submission> submissions = selectSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null),
                query.annotatorIds());
        if (submissions.isEmpty()) {
            return AppResult.ok(new IntervalConflictList(
                    List.of(), 0, 0, documentText(query.documentId()), List.of(), 0, List.of(),
                    List.of(), 0, 0, false, List.of(), false,
                    roundFrozen(access.task(), round)));
        }
        String documentText = documentText(query.documentId());
        List<IntervalAnnotation> annotations = new ArrayList<>();
        List<ParsedSubmission> parsedSubmissions = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (Submission submission : submissions) {
            String annotatorName = accountName(submission.annotatorId());
            AnnotationContent content = payloadAdapter.empty();
            boolean parsed = true;
            if (isBlank(submission.content())) {
                warnings.add(annotatorName + "的提交为空，已跳过");
                parsed = false;
            } else {
                try {
                    content = payloadAdapter.fromStorageJson(submission.content());
                } catch (RuntimeException ignored) {
                    warnings.add(annotatorName + "的提交解析失败，已跳过");
                    content = payloadAdapter.empty();
                    parsed = false;
                }
            }
            IntervalAnnotationExtractor.Extraction extraction = IntervalAnnotationExtractor.analyze(
                    submission.annotatorId(), annotatorName, content, documentText);
            if (parsed && extraction.hasRawRows() && extraction.annotation().elements().isEmpty()) {
                warnings.add(annotatorName
                        + "的提交文本无法与原文对齐（缺少有效 offset 或文本不是原文子串），已跳过");
            }
            annotations.add(extraction.annotation());
            parsedSubmissions.add(new ParsedSubmission(
                    submission, content, extraction.annotation(), extraction.elementsById()));
        }
        IntervalResult result;
        try {
            result = intervalRule.analyze(annotations, documentText);
        } catch (RuntimeException failure) {
            return AppResult.fail("区间比对失败：" + failure.getMessage());
        }
        if (result == null) {
            return AppResult.fail("区间比对失败：没有返回结果");
        }
        Map<String, AdjudicationRecord> decisions = new LinkedHashMap<>();
        for (AdjudicationRecord decision : adjudicationRepository.findDecisionsByRound(round.roundId())) {
            decisions.putIfAbsent(decision.conflictId(), decision);
        }
        // K3：把本轮专家问题按冲突聚合成行级状态，前端可直接展示“等待专家/已回复”。
        Map<String, ExpertQuestion> questions = expertQuestionReadModel.latestByConflict(
                adjudicationRepository.findExpertQuestionsByRound(round.roundId()));
        List<IntervalConflict> conflicts = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (IntervalBlock block : result.blocks()) {
            String conflictId = "i-" + block.start() + "-" + block.end();
            if (!keys.add(conflictId)) {
                throw new IllegalStateException("区间键重复: " + block.start() + ":" + block.end());
            }
            List<IntervalValue> values = new ArrayList<>();
            for (IntervalCell cell : block.cells()) {
                String rawType = cell.type() == null ? "" : cell.type().trim();
                String type = rawType;
                String value = cell.covered() ? rawType : "";
                boolean hasRange = cell.elementStart() != null && cell.elementEnd() != null;
                boolean exact = hasRange
                        && cell.elementStart() == block.start()
                        && cell.elementEnd() == block.end();
                boolean crossRow = cell.covered() && hasRange
                        && (cell.elementStart() < block.start() || cell.elementEnd() > block.end());
                if (cell.covered() && rawType.isEmpty()) {
                    // CUTTING 轮的 type 全为空，必须给出可选择的稳定值，否则裁定结果为空。
                    type = "切分";
                    String range = hasRange
                            ? cell.elementStart() + "," + cell.elementEnd()
                            : block.start() + ":" + block.end();
                    if (!hasRange || exact) {
                        value = "切分 [" + range + ")";
                    } else {
                        // 标注段跨出当前行区间时只用于展示，不能作为默认采用值。
                        value = (crossRow ? "覆盖更大区间 [" : "标注段 [")
                                + range + ")";
                        crossRow = true;
                    }
                }
                values.add(new IntervalValue(
                        cell.annotatorId(),
                        cell.annotatorName(),
                        type,
                        value,
                        detailOf(annotations, cell.annotatorId(), block),
                        cell.covered(),
                        cell.elementStart(),
                        cell.elementEnd(),
                        crossRow));
            }
            conflicts.add(toConflict(conflictId, block.start(), block.end(),
                    block.text() == null ? "" : block.text(),
                    IntervalAnnotationExtractor.DIFFERENCE_TYPE, values, decisions, questions));
        }
        List<IntervalConflict> relationRows = relationConflicts(
                parsedSubmissions, documentText, decisions, keys, questions);
        conflicts.addAll(relationRows);
        List<AnnotatorSummary> annotators = annotations.stream()
                .map(item -> new AnnotatorSummary(item.annotatorId(), item.annotatorName()))
                .toList();
        List<PairAgreement> pairs = toPairAgreements(result, annotations);
        double maxAgreement = pairs.stream().mapToDouble(PairAgreement::agreement).max()
                .orElse(result.agreement());
        double averageAgreement = pairs.isEmpty() ? result.agreement()
                : pairs.stream().mapToDouble(PairAgreement::agreement).average().orElse(0);
        boolean allAboveEighty = !pairs.isEmpty()
                && pairs.stream().allMatch(pair -> pair.agreement() > 80.0);
        List<AnnotatorSegment> annotatorSegments =
                annotations.stream()
                        .flatMap(item -> item.elements() == null ? java.util.stream.Stream.empty()
                                : item.elements().stream()
                                .filter(element -> element.start() != null && element.end() != null)
                                .map(element -> new AnnotatorSegment(
                                        item.annotatorId(),
                                        item.annotatorName(),
                                        element.start(),
                                        element.end(),
                                        element.text())))
                        .toList();
        return AppResult.ok(new IntervalConflictList(
                        annotators,
                        result.agreement(),
                        result.difference(),
                        documentText,
                        List.copyOf(conflicts),
                        relationRows.size(),
                        List.copyOf(warnings),
                        pairs,
                        round1(maxAgreement),
                        round1(averageAgreement),
                        allAboveEighty,
                        annotatorSegments,
                        true,
                        roundFrozen(access.task(), round)),
                List.of("裁定区间冲突", "提交领域专家"));
    }

    private List<PairAgreement> pairAgreements(List<Submission> submissions, String documentId) {
        List<PairAgreement> pairs = new ArrayList<>();
        if (submissions == null || submissions.size() < 2) {
            return pairs;
        }
        String text = documentText(documentId);
        List<IntervalAnnotation> annotations = new ArrayList<>();
        for (Submission submission : submissions) {
            try {
                AnnotationContent content = payloadAdapter.fromStorageJson(submission.content());
                IntervalAnnotationExtractor.Extraction extraction = IntervalAnnotationExtractor.analyze(
                        submission.annotatorId(), accountName(submission.annotatorId()), content, text);
                annotations.add(extraction.annotation());
            } catch (RuntimeException ignored) {
                // 单个提交解析失败不参与一致度；就绪检查会暴露数据不完整。
            }
        }
        if (annotations.size() < 2) {
            return pairs;
        }
        return toPairAgreements(intervalRule.analyze(annotations, text), annotations);
    }

    /** 把区间算法的逐对结果映射为展示 DTO，保证页面与门禁使用同一批数字。 */
    private List<PairAgreement> toPairAgreements(
            IntervalResult result, List<IntervalAnnotation> annotations) {
        List<PairAgreement> pairs = new ArrayList<>();
        if (result == null || result.pairs() == null) {
            return pairs;
        }
        Map<String, String> names = new HashMap<>();
        for (IntervalAnnotation annotation : annotations) {
            if (annotation != null && annotation.annotatorId() != null) {
                names.put(annotation.annotatorId(), annotation.annotatorName());
            }
        }
        for (IntervalPairAgreement pair : result.pairs()) {
            if (pair == null) {
                continue;
            }
            double agreement = round1(pair.agreement());
            pairs.add(new PairAgreement(
                    pair.leftAnnotatorId(), names.getOrDefault(pair.leftAnnotatorId(), pair.leftAnnotatorId()),
                    pair.rightAnnotatorId(), names.getOrDefault(pair.rightAnnotatorId(), pair.rightAnnotatorId()),
                    agreement, round1(100.0 - agreement)));
        }
        return pairs;
    }

    @Transactional(readOnly = true)
    public AppResult<ResolvedDiagramView> resolvedDiagram(
            String credential, String taskId, String documentId, RoundType roundType) {
        AuthAttempt auth = authenticate(credential, null, null);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        if (!canReadTaskData(task, auth.actor().user())) {
            return AppResult.fail("无权查看该任务的图示");
        }
        TaskRound round = currentRound(task, documentId, roundType);
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        CutVersion cut = unifiedCutFor(task, round, documentId);
        if (cut == null) {
            return AppResult.fail("统一切分尚未生成");
        }
        List<Submission> submissions = validSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null));
        Map<String, AdjudicationRecord> decisions = decisionsOf(round.roundId());
        FinalAnnotationComposer.Result composed = finalAnnotationComposer.compose(
                cut, documentText(documentId), submissions, new ArrayList<>(decisions.values()));
        if (composed == null) {
            return AppResult.fail("暂无可用于生成图示的提交");
        }
        Set<String> conflicts;
        try {
            conflicts = currentConflictIds(round, documentId);
        } catch (RuntimeException ignored) {
            conflicts = Set.of();
        }
        int decided = 0;
        for (String conflictId : conflicts) {
            if (effectiveDecision(decisions.get(conflictId))) {
                decided++;
            }
        }
        List<Map<String, Object>> diagram = composed.diagram();
        Diagram authoritative = annotationRepository.findAuthoritativeDiagram(round.roundId())
                .orElse(null);
        if (authoritative != null && authoritative.layout() != null
                && !authoritative.layout().isBlank()) {
            diagram = payloadAdapter.listFromJson(authoritative.layout());
        }
        List<Map<String, Object>> segments = composed.snapshot().elements().stream()
                .map(element -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", element.elementId());
                    row.put("text", element.content());
                    row.put("type", element.typeCode());
                    return row;
                })
                .toList();
        return AppResult.ok(new ResolvedDiagramView(
                round.roundId(), composed.baseAnnotatorId(), composed.relationAnnotatorId(),
                composed.snapshot().elements().size(), composed.snapshot().relations().size(),
                decided, Math.max(0, conflicts.size() - decided), diagram, segments,
                relationRows(composed.snapshot().relations()),
                authoritative == null ? null : authoritative.diagramId()));
    }

    // 与最终结果确认保持一致的关系行结构，供图示审查页展示与当前权威图示同源的语法树。
    private List<Map<String, Object>> relationRows(List<Relation> relations) {
        List<Map<String, Object>> relationRows = new ArrayList<>();
        if (relations == null) return relationRows;
        for (Relation relation : relations) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", !isBlank(relation.relationNo()) ? relation.relationNo() : relation.relationId());
            row.put("relationId", relation.relationId());
            row.put("type", relation.type());
            row.put("members", relation.elementIds());
            row.put("formal", relation.formalExpression());
            row.put("direction", relation.direction());
            relationRows.add(row);
        }
        return relationRows;
    }

    @Transactional
    public AppResult<ResolvedDiagramView> reviewDiagramData(
            String credential, String taskId, String documentId, RoundType roundType) {
        AuthAttempt auth = authenticate(credential, null, null);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        if (!canReadTaskData(task, auth.actor().user())) {
            return AppResult.fail("无权查看该任务的图示");
        }
        TaskRound round = currentRound(task, documentId, roundType);
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        Diagram authoritative = annotationRepository.findAuthoritativeDiagram(round.roundId())
                .orElse(null);
        CutVersion cut = unifiedCutFor(task, round, documentId);
        if (authoritative == null && cut == null) {
            return AppResult.fail("暂无可审查的图示");
        }
        List<Submission> submissions = validSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null));
        FinalAnnotationComposer.Result composed = cut == null ? null
                : finalAnnotationComposer.compose(cut, documentText(documentId), submissions,
                        new ArrayList<>(decisionsOf(round.roundId()).values()));
        List<Map<String, Object>> diagram = authoritative != null
                && authoritative.layout() != null && !authoritative.layout().isBlank()
                ? payloadAdapter.listFromJson(authoritative.layout())
                : (composed == null ? List.of() : composed.diagram());
        // 兼容修复：历史任务可能已提交本轮并进入图示审查，但旧流程没有落权威图示；
        // 首次打开审查页时把按已提交结果合成的图示固化为权威图示，避免“有图却不能审查”。
        if (authoritative == null && composed != null && !diagram.isEmpty()
                && task.status() != TaskStatus.CONFIRMED
                && taskRepository.isRoundSubmitted(round.roundId())) {
            var template = composed.snapshot().diagram();
            if (template != null) {
                String effectiveReviewer = task.effectiveFinalReviewerId();
                String authorId = isBlank(effectiveReviewer)
                        ? auth.actor().user().accountId() : effectiveReviewer;
                String elementVersionId = annotationRepository.saveElements(
                        cut.versionId(), composed.snapshot().elements());
                String relationVersionId = annotationRepository.saveRelations(
                        elementVersionId, composed.snapshot().relations());
                String createdId = annotationRepository.saveDiagram(new Diagram(
                        null, relationVersionId, template.nodes(), template.edges(), template.layout(),
                        1, null, authorId, LocalDateTime.now(), round.roundId(), "ARBITER", true));
                authoritative = annotationRepository.findDiagram(createdId).orElse(null);
            }
        }
        List<Map<String, Object>> segments = composed == null ? List.of()
                : composed.snapshot().elements().stream().map(element -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", element.elementId());
                    row.put("text", element.content());
                    row.put("type", element.typeCode());
                    return row;
                }).toList();
        return AppResult.ok(new ResolvedDiagramView(round.roundId(),
                composed == null ? null : composed.baseAnnotatorId(),
                composed == null ? null : composed.relationAnnotatorId(),
                composed == null ? 0 : composed.snapshot().elements().size(),
                composed == null ? 0 : composed.snapshot().relations().size(),
                0, 0, diagram, segments,
                composed == null ? List.of() : relationRows(composed.snapshot().relations()),
                authoritative == null ? null : authoritative.diagramId()));
    }

    @Transactional(readOnly = true)
    public AppResult<List<SubmissionDiagramView>> submissionDiagrams(
            String credential, String taskId, String documentId, RoundType roundType) {
        AuthAttempt auth = authenticate(credential, null, null);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        if (!canReadTaskData(task, auth.actor().user())) {
            return AppResult.fail("无权查看该任务的图示");
        }
        TaskRound round = currentRound(task, documentId, roundType);
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        List<SubmissionDiagramView> views = new ArrayList<>();
        for (Submission submission : validSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null))) {
            Diagram diagram = annotationRepository
                    .findDiagramByRound(round.roundId(), submission.annotatorId()).orElse(null);
            String layout = diagram == null ? null : diagram.layout();
            if (layout == null || layout.isBlank()) {
                try {
                    AnnotationContent content = payloadAdapter.fromStorageJson(submission.content());
                    layout = payloadAdapter.listToJson(content.diagram());
                } catch (RuntimeException ignored) {
                    layout = null;
                }
            }
            if (layout != null && !layout.isBlank()) {
                views.add(new SubmissionDiagramView(
                        submission.annotatorId(), accountName(submission.annotatorId()),
                        diagram == null ? null : diagram.diagramId(), layout));
            }
        }
        return AppResult.ok(views);
    }

    private String persistArbiterDiagram(
            AnnotationTask task, String documentId, TaskRound round, String authorId,
            LocalDateTime now, List<Map<String, Object>> diagramOverride) {
        if (task == null || round == null) {
            return null;
        }
        CutVersion cut = unifiedCutFor(task, round, documentId);
        if (cut == null) {
            return null;
        }
        List<Submission> submissions = validSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null));
        FinalAnnotationComposer.Result composed = finalAnnotationComposer.compose(
                cut, documentText(documentId), submissions,
                new ArrayList<>(decisionsOf(round.roundId()).values()));
        if (composed == null) {
            return null;
        }
        AnnotationVersionChainBuilder.DiagramTemplate template = composed.snapshot().diagram();
        if (diagramOverride != null && !diagramOverride.isEmpty()) {
            template = AnnotationVersionChainBuilder.diagramOf(
                    new AnnotationContent(List.of(), List.of(), List.of(), diagramOverride),
                    payloadAdapter);
        }
        if (template == null) {
            return null;
        }
        String elementVersionId = annotationRepository.saveElements(
                cut.versionId(), composed.snapshot().elements());
        String relationVersionId = annotationRepository.saveRelations(
                elementVersionId, composed.snapshot().relations());
        return annotationRepository.saveDiagram(new Diagram(
                null, relationVersionId, template.nodes(), template.edges(), template.layout(),
                1, null, authorId, now, round.roundId(), "ARBITER", true));
    }

    @Transactional
    public AppResult<String> saveArbiterDiagram(
            String credential, SaveArbiterDiagramCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, FINAL_REVIEWER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command == null || isBlank(command.taskId())) {
            return AppResult.fail("缺少任务编号");
        }
        TaskAccess access = finalReviewerTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        if (access.task().status() == TaskStatus.CONFIRMED) {
            return AppResult.fail(CONFIRMED_READONLY + "，不能修改裁决图示");
        }
        if (!inArbitrationStage(access.task().status())) {
            return AppResult.fail("任务尚未进入裁定阶段");
        }
        TaskRound round = currentRound(access.task(), command.documentId(), command.round());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        String diagramId = persistArbiterDiagram(access.task(), command.documentId(), round,
                auth.actor().user().accountId(), LocalDateTime.now(), command.diagram());
        if (diagramId == null) {
            return AppResult.fail("暂无可保存的裁定图示");
        }
        return AppResult.ok(diagramId);
    }

    @Transactional
    public AppResult<Void> decide(String credential, DecideCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        TaskAccess access = arbiterTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        if (access.task().status() == TaskStatus.CONFIRMED) {
            return AppResult.fail(CONFIRMED_READONLY + "，不能继续裁定冲突");
        }
        if (!inArbitrationStage(access.task().status())) {
            return AppResult.fail("任务尚未进入裁定阶段");
        }
        if (isBlank(command.conflictId())) {
            return AppResult.fail("缺少冲突编号");
        }
        if (isBlank(command.reason())) {
            return AppResult.fail("请填写裁定理由");
        }
        if (FieldLimits.exceeds(command.reason(), FieldLimits.DECISION_REASON)) {
            return AppResult.fail("裁定理由不能超过 " + FieldLimits.DECISION_REASON + " 个字符");
        }
        TaskRound round = currentRound(access.task(), command.documentId(), command.round());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        // 冲突编号必须由当前轮次的服务端比对结果产生，不能接受客户端自造的 i-start-end。
        if (roundFrozen(access.task(), round)) {
            return AppResult.fail("本轮裁定已提交，当前不可修改");
        }
        if (!allAnnotatorsSubmitted(access.task(), round)) {
            return AppResult.fail("本轮尚有标注员未提交或提交已被退回，暂不能裁定");
        }
        if (!conflictBelongsToRound(round, command.documentId(), command.conflictId())) {
            return AppResult.fail("冲突不属于当前轮次，请刷新后重新裁定");
        }
        int[] conflictRange = ExpertQuestionReadModel.parseRange(command.conflictId());
        if (conflictRange != null) {
            boolean startOutside = command.targetStart() != null
                    && (command.targetStart() < conflictRange[0]
                    || command.targetStart() > conflictRange[1]);
            boolean endOutside = command.targetEnd() != null
                    && (command.targetEnd() < conflictRange[0]
                    || command.targetEnd() > conflictRange[1]);
            if (startOutside || endOutside) {
                return AppResult.fail("裁定的切分点不在冲突区间内");
            }
        }
        if (!isBlank(command.expertReplyId())) {
            ExpertReply reply = adjudicationRepository.findExpertReply(command.expertReplyId())
                    .orElse(null);
            if (reply == null) {
                return AppResult.fail("专家回复不存在，请刷新后重新裁定");
            }
            ExpertQuestion question = adjudicationRepository.findExpertQuestion(reply.questionId())
                    .orElse(null);
            if (question == null
                    || !command.taskId().equals(question.taskId())
                    || !command.conflictId().equals(question.conflictId())) {
                return AppResult.fail("专家回复不属于该冲突，请刷新后重新裁定");
            }
        }
        // 幂等保护：同一轮次内同一冲突只允许有一条有效裁定。
        // “提交专家”只是把冲突挂起，专家回复后允许覆盖旧记录，而不是新增一条（表上有唯一约束）。
        AdjudicationRecord existing = decisionsOf(round.roundId()).get(command.conflictId());
        AdjudicationRecord record = new AdjudicationRecord(
                existing == null ? null : existing.decisionId(),
                command.taskId(),
                command.documentId(),
                round.type(),
                round.roundId(),
                command.conflictId(),
                command.differenceType(),
                command.differenceObject(),
                command.valueA(),
                command.valueB(),
                command.method(),
                command.result(),
                auth.actor().user().accountId(),
                LocalDateTime.now(),
                null,
                null,
                null,
                command.reason(),
                command.expertReplyId(),
                conflictKind(command, round),
                targetStart(command),
                targetEnd(command),
                command.selectedAnnotatorId(),
                command.selectedPayload() != null ? command.selectedPayload() : command.result());
        try {
            if (existing == null) {
                adjudicationRepository.saveDecision(record);
            } else {
                adjudicationRepository.updateDecision(record);
            }
        } catch (DataConflictException conflict) {
            return AppResult.fail(conflict.getMessage());
        }
        annotationRepository.invalidateAuthoritativeDiagrams(round.roundId());
        // 单条裁定只保存/更新草稿，不自动推进轮次；由“提交本轮裁定”显式冻结并推进。
        return AppResult.ok(null, List.of("继续裁定", "查看未裁定项"));
    }

    @Transactional
    public AppResult<Void> submitRound(String credential, RoundSubmitCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command == null || isBlank(command.taskId()) || isBlank(command.documentId())
                || command.round() == null) {
            return AppResult.fail("缺少提交轮次参数");
        }
        TaskAccess access = arbiterTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        AnnotationTask task = access.task();
        if (task.status() == TaskStatus.CONFIRMED) {
            return AppResult.fail(CONFIRMED_READONLY + "，不能提交裁定");
        }
        TaskRound round = currentRound(task, command.documentId(), command.round());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        if (roundFrozen(task, round)) {
            // 兼容修复：历史数据可能已记录切分轮提交，但因旧版忽略专家裁定而未推进阶段。
            if (command.round() == RoundType.CUTTING && task.status() == TaskStatus.CUTTING_PENDING) {
                tryAdvanceToStructured(task, auth.actor().user().accountId(), LocalDateTime.now(),
                        cuttingHighAgreement(round, command.documentId()));
            }
            return AppResult.ok(null);
        }
        if (!allAnnotatorsSubmitted(task, round)) {
            return AppResult.fail("本轮尚有标注员未提交或提交已被退回，暂不能提交");
        }
        LocalDateTime now = LocalDateTime.now();
        if (command.round() == RoundType.CUTTING) {
            if (!pendingExpertConflictIds(task, round).isEmpty()) {
                return AppResult.fail("仍有待回复的专家问题，请等待专家回复后再提交");
            }
            boolean highAgreement = cuttingHighAgreement(round, command.documentId());
            TaskWorkflow workflow = workflowOf(task);
            if (workflow.arbitrationRequired() && !highAgreement) {
                Set<String> conflicts;
                try {
                    conflicts = currentConflictIds(round, command.documentId());
                } catch (RuntimeException failure) {
                    conflicts = Set.of();
                }
                Map<String, AdjudicationRecord> decisions = decisionsOf(round.roundId());
                for (String conflictId : conflicts) {
                    if (!effectiveDecision(decisions.get(conflictId))) {
                        return AppResult.fail("还有未裁定的切分冲突，请先完成裁定");
                    }
                }
            }
            AppResult<UnifiedCutView> unified = unifiedCut(credential,
                    new UnifiedCutCommand(command.taskId(), command.documentId(), null));
            if (!unified.success()) {
                return AppResult.fail(unified.message());
            }
            taskRepository.markRoundSubmitted(round.roundId(), task.taskId(), command.documentId(),
                    RoundType.CUTTING.name(), auth.actor().user().accountId(), now);
            return AppResult.ok(null, List.of("生成统一切分"));
        }
        if (command.round() == RoundType.STRUCTURED) {
            if (validSubmissions(annotationRepository.findSubmissionsByRound(round.roundId(), null)).isEmpty()) {
                return AppResult.fail("当前尚无标注轮提交的分歧");
            }
            if (!pendingExpertConflictIds(task, round).isEmpty()) {
                return AppResult.fail("仍有待回复的专家问题，请等待专家回复后再提交");
            }
            Set<String> conflicts;
            try {
                conflicts = currentConflictIds(round, command.documentId());
            } catch (RuntimeException failure) {
                conflicts = Set.of();
            }
            Map<String, AdjudicationRecord> decisions = decisionsOf(round.roundId());
            for (String conflictId : conflicts) {
                if (!effectiveDecision(decisions.get(conflictId))) {
                    return AppResult.fail("本轮仍有未裁定分歧，不能提交");
                }
            }
            // 提交标注轮后如尚无权威图示，按当前裁定合成结果固化一份，
            // 后续图示审查/最终确认都围绕这份权威图示进行。
            if (annotationRepository.findAuthoritativeDiagram(round.roundId()).isEmpty()) {
                persistArbiterDiagram(task, command.documentId(), round,
                        auth.actor().user().accountId(), now, null);
            }
            taskRepository.markRoundSubmitted(round.roundId(), task.taskId(), command.documentId(),
                    RoundType.STRUCTURED.name(), auth.actor().user().accountId(), now);
            return AppResult.ok(null, List.of("查看最终结果"));
        }
        return AppResult.fail("不支持的轮次类型");
    }

    /**
     * 退回到上游轮次：最终确认阶段由最终审核人退回结构化或切分轮；
     * 结构化待裁定阶段由任务仲裁员继续退回切分轮。每次退回都会清理下游失效产物并记录变更日志。
     */
    @Transactional
    public AppResult<Void> returnToRound(String credential, ReturnToRoundCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command == null || isBlank(command.taskId()) || isBlank(command.documentId())) {
            return AppResult.fail("缺少退回参数");
        }
        String reason = command.reason() == null ? "" : command.reason().trim();
        if (reason.isEmpty()) {
            return AppResult.fail("请填写退回原因");
        }
        if (reason.length() > 500) {
            return AppResult.fail("退回原因不能超过 500 个字符");
        }
        String targetRaw = command.targetRound() == null
                ? "" : command.targetRound().trim().toUpperCase(Locale.ROOT);
        RoundType targetRound;
        if ("STRUCTURED".equals(targetRaw)) {
            targetRound = RoundType.STRUCTURED;
        } else if ("CUTTING".equals(targetRaw)) {
            targetRound = RoundType.CUTTING;
        } else {
            return AppResult.fail("退回目标轮次不正确");
        }
        AnnotationTask task = taskRepository.findById(command.taskId()).orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        if (task.status() == TaskStatus.WITHDRAWN) {
            return AppResult.fail("任务已撤回，不能退回");
        }
        if (task.status() == TaskStatus.CONFIRMED) {
            return AppResult.fail("任务已确认，只读状态不能退回");
        }
        if (!taskDocumentIds(task).contains(command.documentId())) {
            return AppResult.fail("文书不属于当前任务");
        }
        String accountId = auth.actor().user().accountId();
        boolean taskArbiter = accountId != null && accountId.equals(task.arbiterId());
        boolean finalReviewer = accountId != null && accountId.equals(task.effectiveFinalReviewerId());
        if (!taskArbiter && !finalReviewer) {
            return AppResult.fail(ARBITER_FORBIDDEN);
        }
        TaskPhase phase = stateResolver.resolve(task).phase();
        if (phase == TaskPhase.FINAL_CONFIRM_PENDING) {
            if (!finalReviewer) {
                return AppResult.fail("只有本任务最终审查人可以退回最终确认");
            }
        } else if (phase == TaskPhase.STRUCTURED_ARBITRATING) {
            if (!taskArbiter) {
                return AppResult.fail(ARBITER_FORBIDDEN);
            }
            if (targetRound != RoundType.CUTTING) {
                return AppResult.fail("当前阶段只能退回到切分轮");
            }
        } else {
            return AppResult.fail("当前阶段不能退回到指定轮次");
        }
        LocalDateTime now = LocalDateTime.now();
        TaskStatus beforeStatus = task.status();
        if (targetRound == RoundType.STRUCTURED) {
            return returnToStructuredRound(task, command.documentId(), accountId, reason, beforeStatus, now);
        }
        return returnToCuttingRound(task, command.documentId(), accountId, reason, beforeStatus, now);
    }

    private AppResult<Void> returnToStructuredRound(AnnotationTask task, String documentId,
                                                    String operatorId, String reason,
                                                    TaskStatus beforeStatus, LocalDateTime now) {
        TaskRound round = roundPolicy.openRound(
                taskRepository, task.taskId(), documentId, RoundType.STRUCTURED).orElse(null);
        if (round == null) {
            return AppResult.fail("当前结构化轮次不存在");
        }
        taskRepository.withdrawRoundSubmission(round.roundId(), now);
        annotationRepository.invalidateAuthoritativeDiagrams(round.roundId());
        adjudicationRepository.deleteDiagramReviews(task.taskId(), documentId);
        adjudicationRepository.deleteFinalVersions(task.taskId(), documentId, VersionType.FINAL);
        taskRepository.saveChangeLog(new TaskChangeLog(
                task.taskId(), operatorId, now, "RETURN_TO_STRUCTURED",
                beforeStatus, TaskStatus.STRUCTURED_PENDING,
                "退回目标轮次：STRUCTURED（第" + round.sequence() + "轮，轮次编号"
                        + round.roundId() + "）；原因：" + reason));
        return AppResult.ok(null, List.of("继续裁定"));
    }

    private AppResult<Void> returnToCuttingRound(AnnotationTask task, String documentId,
                                                 String operatorId, String reason,
                                                 TaskStatus beforeStatus, LocalDateTime now) {
        List<TaskRound> rounds = taskRepository.findRounds(task.taskId(), documentId);
        TaskRound cutting = chooseCuttingRound(rounds);
        if (cutting == null) {
            return AppResult.fail("当前切分轮次不存在");
        }
        taskLifecycleService.closeAllRounds(task);
        taskRepository.reopenRound(cutting.roundId());
        taskRepository.withdrawRoundSubmission(cutting.roundId(), now);
        taskRepository.updateStatus(task.taskId(), TaskStatus.CUTTING_PENDING, operatorId, now);
        for (TaskRound round : rounds) {
            if (round != null && (round.type() == RoundType.CUTTING
                    || round.type() == RoundType.STRUCTURED)) {
                annotationRepository.invalidateAuthoritativeDiagrams(round.roundId());
            }
        }
        adjudicationRepository.deleteDiagramReviews(task.taskId(), documentId);
        adjudicationRepository.deleteFinalVersions(task.taskId(), documentId, VersionType.FINAL);
        annotationRepository.deleteUnifiedCutVersion(cutting.roundId(), null);
        taskRepository.saveChangeLog(new TaskChangeLog(
                task.taskId(), operatorId, now, "RETURN_TO_CUTTING",
                beforeStatus, TaskStatus.CUTTING_PENDING,
                "退回目标轮次：CUTTING（第" + cutting.sequence() + "轮，轮次编号"
                        + cutting.roundId() + "）；原因：" + reason));
        return AppResult.ok(null, List.of("继续裁定"));
    }

    /** 优先选择仍有统一切分的切分轮，其次选择序号最新的切分轮。 */
    private TaskRound chooseCuttingRound(List<TaskRound> rounds) {
        if (rounds == null || rounds.isEmpty()) {
            return null;
        }
        List<TaskRound> cuttingRounds = rounds.stream()
                .filter(round -> round != null && round.type() == RoundType.CUTTING)
                .toList();
        if (cuttingRounds.isEmpty()) {
            return null;
        }
        List<TaskRound> withUnifiedCut = cuttingRounds.stream()
                .filter(round -> annotationRepository.findCutVersionByRound(round.roundId(), null).isPresent())
                .toList();
        List<TaskRound> pool = withUnifiedCut.isEmpty() ? cuttingRounds : withUnifiedCut;
        Comparator<TaskRound> latest = Comparator
                .comparingInt(TaskRound::sequence)
                .thenComparing(round -> round.openedAt() == null
                        ? LocalDateTime.MIN : round.openedAt());
        return pool.stream().max(latest).orElse(null);
    }

    /**
     * 裁定前退回修改：只允许在轮次尚未提交裁定/冻结前，将选定标注员本轮最新有效提交置为
     * RETURNED，清空本轮已保存裁定与权威图示；任务处于待裁定阶段时同步置为 REOPENED。
     */
    @Transactional
    public AppResult<Void> returnRoundSubmissions(String credential, RoundReturnCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command == null || isBlank(command.taskId())) {
            return AppResult.fail("缺少退回参数");
        }
        AnnotationTask task = taskRepository.findById(command.taskId()).orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        String accountId = auth.actor().user().accountId();
        if (accountId == null || !accountId.equals(task.arbiterId())) {
            return AppResult.fail(ARBITER_FORBIDDEN);
        }
        if (task.status() == TaskStatus.WITHDRAWN) {
            return AppResult.fail("任务已撤回，不能退回提交");
        }
        if (task.status() == TaskStatus.CONFIRMED) {
            return AppResult.fail("任务已确认，只读状态不能退回提交");
        }
        if (isBlank(command.documentId()) || command.round() == null) {
            return AppResult.fail("缺少退回参数");
        }
        List<String> requestedAnnotators = command.annotatorIds() == null ? List.of()
                : command.annotatorIds().stream()
                        .filter(id -> id != null && !id.isBlank())
                        .map(String::trim)
                        .distinct()
                        .toList();
        if (requestedAnnotators.isEmpty()) {
            return AppResult.fail("请选择要退回的标注员");
        }
        String reason = command.reason() == null ? "" : command.reason().trim();
        if (reason.isEmpty()) {
            return AppResult.fail("退回原因不能为空");
        }
        TaskRound round = currentRound(task, command.documentId(), command.round());
        if (round == null || round.closedAt() != null || round.type() != command.round()) {
            return AppResult.fail("当前轮次不存在或已关闭，不能退回");
        }
        if (roundFrozen(task, round) || taskRepository.isRoundSubmitted(round.roundId())) {
            return AppResult.fail("本轮裁定已提交，当前轮次已冻结，请退回上游轮次后重新处理");
        }
        boolean clearCuttingArtifacts = false;
        if (round.type() == RoundType.CUTTING
                && annotationRepository.findCutVersionByRound(round.roundId(), null).isPresent()) {
            TaskPhase phase = stateResolver.resolve(task).phase();
            if (phase != TaskPhase.CUTTING_ARBITRATING) {
                return AppResult.fail("本轮已生成统一切分，当前阶段不能直接退回");
            }
            // 切分待裁定阶段允许退回标注员重做：清空旧统一切分及其下游产物，重新提交后重新生成。
            clearCuttingArtifacts = true;
        }
        List<String> taskAnnotators = taskAnnotatorIds(task);
        Map<String, String> submissionIds = new LinkedHashMap<>();
        for (String annotatorId : requestedAnnotators) {
            if (!taskAnnotators.contains(annotatorId)) {
                return AppResult.fail("所选标注员不属于当前任务");
            }
            Submission active = latestActiveSubmission(
                    annotationRepository.findSubmissionsByRound(round.roundId(), annotatorId));
            if (active == null || isBlank(active.submissionId())) {
                return AppResult.fail("所选标注员本轮没有可退回的提交");
            }
            submissionIds.put(annotatorId, active.submissionId());
        }
        // 全部标注员校验通过后再写库，避免部分退回。
        for (String submissionId : submissionIds.values()) {
            annotationRepository.updateSubmissionStatus(submissionId, SubmissionStatus.RETURNED,
                    reason, "仲裁员退回修改");
        }
        adjudicationRepository.deleteDecisionsByRound(round.roundId());
        annotationRepository.invalidateAuthoritativeDiagrams(round.roundId());
        if (clearCuttingArtifacts) {
            annotationRepository.deleteUnifiedCutVersion(round.roundId(), null);
            adjudicationRepository.deleteFinalVersions(task.taskId(), command.documentId(), VersionType.FINAL);
            adjudicationRepository.deleteDiagramReviews(task.taskId(), command.documentId());
        }
        LocalDateTime now = LocalDateTime.now();
        if (task.status() == TaskStatus.CUTTING_PENDING
                || task.status() == TaskStatus.STRUCTURED_PENDING) {
            taskRepository.updateStatus(task.taskId(), TaskStatus.REOPENED, accountId, now);
        }
        String roundLabel = round.type() == RoundType.CUTTING ? "切分轮" : "标注轮";
        String content = "任务《" + taskName(task) + "》的" + roundLabel
                + "提交被退回修改，请修改后重新提交。原因：" + reason
                + "。定位：/annotate?taskId=" + task.taskId()
                + "&documentId=" + command.documentId();
        eventPublisher.publishEvent(new DomainNotificationEvent(
                new ArrayList<>(requestedAnnotators), "TASK_RETURNED", "提交被退回修改",
                content, false));
        return AppResult.ok(null, List.of("查看标注进度"));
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
            if (latest == null || (submission.submittedAt() != null
                    && (latest.submittedAt() == null
                    || submission.submittedAt().isAfter(latest.submittedAt())))) {
                latest = submission;
            }
        }
        return latest;
    }

    @Transactional
    public AppResult<ExpertQuestionCreated> askExpert(String credential, ExpertQuestionCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        TaskAccess access = arbiterTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        if (access.task().status() == TaskStatus.CONFIRMED) {
            return AppResult.fail(CONFIRMED_READONLY + "，不能提交领域专家");
        }
        if (!inArbitrationStage(access.task().status())) {
            return AppResult.fail("任务尚未进入裁定阶段");
        }
        if (isBlank(command.expertId())) {
            return AppResult.fail("请选择领域专家");
        }
        if (isBlank(command.conflictId())) {
            return AppResult.fail("缺少冲突编号");
        }
        // 指南条款与冲突标签至少要有一项，避免提交一个没有任何依据的空问题。
        if (isBlank(command.guideClause()) && isBlank(command.conflictLabel())) {
            return AppResult.fail("请填写指南条款或冲突标签后再提交领域专家");
        }
        if (FieldLimits.exceeds(command.guideClause(), FieldLimits.EXPERT_GUIDE_CLAUSE)) {
            return AppResult.fail("指南条款不能超过 " + FieldLimits.EXPERT_GUIDE_CLAUSE + " 个字符");
        }
        if (FieldLimits.exceeds(command.conflictLabel(), FieldLimits.EXPERT_CONFLICT_LABEL)) {
            return AppResult.fail("冲突标签不能超过 " + FieldLimits.EXPERT_CONFLICT_LABEL + " 个字符");
        }
        if (FieldLimits.exceeds(command.annotatorResults(), FieldLimits.EXPERT_ANNOTATOR_RESULTS)) {
            return AppResult.fail("标注员结果概述不能超过 " + FieldLimits.EXPERT_ANNOTATOR_RESULTS + " 个字符");
        }
        if (FieldLimits.exceeds(command.note(), FieldLimits.EXPERT_NOTE)) {
            return AppResult.fail("专家问题说明不能超过 " + FieldLimits.EXPERT_NOTE + " 个字符");
        }
        AnnotationTask task = access.task();
        String documentId = expertQuestionDraftFactory.resolveDocumentId(task, command);
        if (isBlank(documentId) || !taskDocumentIds(task).contains(documentId)) {
            return AppResult.fail("该文书不属于当前任务");
        }
        // 用 RoundPolicy 取当前轮，避免把问题挂到已关闭轮次或错误阶段的冲突上。
        TaskRound round = currentRound(task, documentId, command.round());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        if (!allAnnotatorsSubmitted(task, round)) {
            return AppResult.fail("本轮尚有标注员未提交或提交已被退回，暂不能裁定");
        }
        if (!conflictBelongsToRound(round, documentId, command.conflictId())) {
            return AppResult.fail("冲突不属于当前轮次，请刷新后重试");
        }
        // 幂等：同一轮次同一冲突已有 PENDING 时复用同一问题，重复点击不会新增行。
        ExpertQuestion pending = pendingQuestion(round.roundId(), task.taskId(), command.conflictId());
        if (pending != null) {
            return new AppResult<>(true, "该冲突已有待回复的专家问题",
                    new ExpertQuestionCreated(pending.questionId()), List.of("查看待回复问题"));
        }
        // 交给专家前保存仲裁员当前图示，专家看到/接手的是这份权威图示。
        persistArbiterDiagram(task, documentId, round, auth.actor().user().accountId(),
                LocalDateTime.now(), command.diagram());
        ExpertQuestion question = expertQuestionDraftFactory.build(task, documentId, round, command);
        String questionId;
        try {
            questionId = adjudicationRepository.saveExpertQuestion(question);
        } catch (DataConflictException conflict) {
            // 并发提交时唯一索引兜底：重新读取已存在的 PENDING，仍返回同一 questionId。
            ExpertQuestion raced = pendingQuestion(round.roundId(), task.taskId(), command.conflictId());
            if (raced != null) {
                return new AppResult<>(true, "该冲突已有待回复的专家问题",
                        new ExpertQuestionCreated(raced.questionId()), List.of("查看待回复问题"));
            }
            return AppResult.fail(conflict.getMessage());
        }
        return AppResult.ok(new ExpertQuestionCreated(questionId), List.of("查看待回复问题"));
    }

    /** 优先按轮次查 PENDING；迁移前的历史数据 round_id 为空时回退到任务+冲突。 */
    private ExpertQuestion pendingQuestion(String roundId, String taskId, String conflictId) {
        if (!isBlank(roundId)) {
            ExpertQuestion byRound = adjudicationRepository
                    .findPendingExpertQuestionByRound(roundId, conflictId).orElse(null);
            if (byRound != null) {
                return byRound;
            }
        }
        return adjudicationRepository.findPendingExpertQuestion(taskId, conflictId).orElse(null);
    }

    /**
     * 校验冲突确实属于当前轮次。若本轮提交不足或比对失败，无法计算冲突集合时放行，
     * 由冲突键与区间解析继续兜底，避免历史/残缺数据完全无法提问。
     */
    private boolean conflictBelongsToRound(TaskRound round, String documentId, String conflictId) {
        Set<String> conflicts;
        try {
            conflicts = currentConflictIds(round, documentId);
        } catch (RuntimeException failure) {
            return false;
        }
        // 冲突集无法计算（不足两名有效提交）时不在这里拦截；真正的安全边界在
        // mergedCutPoints 只采信当前冲突集内的编号，历史/未知编号不会影响统一切分。
        return conflicts.isEmpty() || conflicts.contains(conflictId);
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<ExpertQuestionView>> expertQuestions(
            String credential, String status, Integer page, Integer size) {
        AuthAttempt auth = authenticate(credential, IdentityType.EXPERT, EXPERT_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        // 专家收件箱默认只看待回复；显式传 ALL/全部 才返回全部状态。
        QuestionStatus questionStatus = QuestionStatus.PENDING;
        if (status != null && !status.isBlank()) {
            if ("ALL".equalsIgnoreCase(status) || "全部".equals(status)) {
                questionStatus = null;
            } else {
                try {
                    questionStatus = QuestionStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    return AppResult.fail("问题状态不正确");
                }
            }
        }
        int pageNo = page == null || page <= 0 ? 1 : page;
        int pageSize = size == null || size <= 0 ? 20 : Math.min(size, 100);
        PageResult<ExpertQuestion> result = adjudicationRepository.findExpertQuestions(
                auth.actor().user().accountId(), questionStatus, pageNo, pageSize);
        List<ExpertQuestionView> records = result.records().stream()
                .map(expertQuestionReadModel::toView)
                .toList();
        return AppResult.ok(new PageResult<>(records, result.total(), result.page(), result.size()));
    }

    /** 仲裁员查看本任务全部专家问题及回复（含已回复/无法判断）。 */
    @Transactional(readOnly = true)
    public AppResult<List<ExpertQuestionView>> expertQuestionsByTask(
            String credential, String taskId, String status) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (isBlank(taskId)) {
            return AppResult.fail("缺少任务编号");
        }
        TaskAccess access = arbiterTask(taskId, auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        QuestionStatus questionStatus = null;
        if (status != null && !status.isBlank()) {
            if ("ALL".equalsIgnoreCase(status) || "全部".equals(status)) {
                questionStatus = null;
            } else {
                try {
                    questionStatus = QuestionStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    return AppResult.fail("问题状态不正确");
                }
            }
        }
        List<ExpertQuestionView> records = adjudicationRepository
                .findExpertQuestionsByTask(taskId, questionStatus).stream()
                .map(expertQuestionReadModel::toView)
                .toList();
        return AppResult.ok(records);
    }

    @Transactional
    public AppResult<String> replyExpert(String credential, ExpertReplyCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.EXPERT, EXPERT_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        ExpertQuestion question = adjudicationRepository.findExpertQuestion(command.questionId()).orElse(null);
        if (question == null) {
            return AppResult.fail("问题不存在");
        }
        if (!auth.actor().user().accountId().equals(question.expertId())) {
            return AppResult.fail("只有被指定的专家可以回复");
        }
        AnnotationTask task = taskRepository.findById(question.taskId()).orElse(null);
        // 历史问题可能缺少任务记录；有任务时禁止已撤回、最终确认后或裁定阶段之外回复。
        if (task != null && task.status() == TaskStatus.WITHDRAWN) {
            return AppResult.fail("任务已撤回，不能回复专家问题");
        }
        if (task != null && task.status() == TaskStatus.CONFIRMED) {
            return AppResult.fail("任务已最终确认，当前为只读状态，不能再回复");
        }
        if (task != null && !inArbitrationStage(task.status())) {
            return AppResult.fail("任务尚未进入裁定阶段，不能回复");
        }
        if (question.status() != QuestionStatus.PENDING) {
            return AppResult.fail("该问题已回复，请勿重复提交");
        }
        if (isBlank(command.conclusion()) && isBlank(command.reason())) {
            return AppResult.fail("请填写回复内容");
        }
        QuestionStatus status = replyStatus(command);
        ExpertReply reply = new ExpertReply(
                null,
                command.questionId(),
                auth.actor().user().accountId(),
                replyContent(command),
                LocalDateTime.now());
        String replyId;
        try {
            replyId = adjudicationRepository.saveExpertReply(reply);
            adjudicationRepository.updateQuestionStatus(command.questionId(), status);
        } catch (DataConflictException conflict) {
            return AppResult.fail(conflict.getMessage());
        }
        saveExpertDiagram(question, command, auth.actor().user().accountId());
        notifyExpertReply(question, reply, replyId);
        return AppResult.ok(replyId, List.of("查看待回复问题"));
    }

    /**
     * 专家回复后通知提问的仲裁员；通知失败不影响回复本身。
     * 通知表暂不支持深链字段，因此把任务名、文书标题、区间与冲突编号写进文案，
     * 并附一条裁定页定位串，供通知界面解析成“去处理”入口。
     */
    private void saveExpertDiagram(ExpertQuestion question, ExpertReplyCommand command, String expertId) {
        if (question == null || command == null || command.diagram() == null
                || command.diagram().isEmpty()) {
            return;
        }
        Diagram base = annotationRepository.findAuthoritativeDiagram(question.roundId()).orElse(null);
        if (base == null || base.relationVersionId() == null) {
            return;
        }
        AnnotationVersionChainBuilder.DiagramTemplate template =
                AnnotationVersionChainBuilder.diagramOf(
                        new AnnotationContent(List.of(), List.of(), List.of(), command.diagram()),
                        payloadAdapter);
        annotationRepository.saveDiagram(new Diagram(
                null, base.relationVersionId(), template.nodes(), template.edges(),
                template.layout(), 1, null, expertId, LocalDateTime.now(),
                question.roundId(), "EXPERT", true));
    }

    private void notifyExpertReply(ExpertQuestion question, ExpertReply reply, String replyId) {
        if (notificationService == null || question == null) {
            return;
        }
        String arbiterId = taskRepository.findById(question.taskId())
                .map(AnnotationTask::arbiterId)
                .filter(id -> !isBlank(id))
                .orElse(null);
        if (arbiterId == null) {
            return;
        }
        ExpertQuestionView view = expertQuestionReadModel.toView(question);
        String taskName = view == null || isBlank(view.taskName()) ? "当前任务" : view.taskName();
        String documentTitle = view == null || isBlank(view.documentTitle())
                ? "本任务文书" : view.documentTitle();
        StringBuilder content = new StringBuilder();
        content.append("领域专家已回复任务《").append(taskName).append("》文书《")
                .append(documentTitle).append("》");
        int[] range = ExpertQuestionReadModel.rangeOf(question);
        if (range != null) {
            content.append("区间 [").append(range[0]).append(", ").append(range[1]).append(") ");
        }
        content.append("的冲突：").append(quoteText(reply.content()));
        String round = question.roundId() == null ? null
                : taskRepository.findRound(question.roundId())
                        .map(item -> item.type() == null ? null : item.type().name())
                        .orElse(null);
        content.append("\n定位：/arbiter/decide?taskId=").append(question.taskId())
                .append("&documentId=").append(question.documentId());
        if (!isBlank(round)) {
            content.append("&round=").append(round);
        }
        content.append("&conflictId=").append(question.conflictId());
        try {
            notificationService.sendInApp(arbiterId, content.toString(), "EXPERT_REPLY");
        } catch (RuntimeException ignored) {
            // 通知失败不应回滚专家回复。
        }
    }

    @Transactional
    public AppResult<Void> reviewDiagram(String credential, DiagramReviewCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, FINAL_REVIEWER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        TaskAccess access = finalReviewerTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        if (access.task().status() == TaskStatus.CONFIRMED) {
            return AppResult.fail(CONFIRMED_READONLY + "，不能继续审查图示");
        }
        if (!inArbitrationStage(access.task().status())) {
            return AppResult.fail("任务尚未进入图示审查阶段");
        }
        if (isBlank(command.diagramId())) {
            return AppResult.fail(DIAGRAM_NOT_READY);
        }
        // 审查目标必须落在当前任务 + 文书 + 轮次内：模板/历史数据传入的临时 id
        // 仍按当前轮解析，但只要 diagramId 真实存在，就必须校验其版本链归属。
        TaskRound round = currentRound(access.task(), command.documentId(), null);
        if (round == null) {
            return AppResult.fail(DIAGRAM_OUT_OF_SCOPE);
        }
        Diagram persisted = annotationRepository.findDiagram(command.diagramId()).orElse(null);
        Diagram diagram;
        if (persisted != null) {
            boolean inScope = annotationRepository
                    .findDiagramInRound(persisted.diagramId(), round.roundId())
                    .isPresent();
            if (!inScope) {
                return AppResult.fail(DIAGRAM_OUT_OF_SCOPE);
            }
            diagram = persisted;
        } else {
            // 前端展示的图示编号可能来自提交内容（临时 id），按当前轮 + 文书解析。
            diagram = resolveDiagramByRound(round);
        }
        if (diagram == null) {
            return AppResult.fail(DIAGRAM_NOT_READY);
        }
        if ((diagram.nodes() == null || diagram.nodes().isEmpty())
                && (diagram.edges() == null || diagram.edges().isEmpty())) {
            return AppResult.fail(DIAGRAM_NOT_READY);
        }
        List<Relation> relations = annotationRepository.findRelationsByVersion(diagram.relationVersionId());
        List<String> consistency = diagramRule.checkConsistency(diagram, relations);
        if (Boolean.TRUE.equals(command.passed()) && consistency != null && !consistency.isEmpty()) {
            return AppResult.fail("图示一致性检查未通过：" + String.join("；", consistency));
        }
        List<String> errors = new ArrayList<>();
        if (command.errors() != null) {
            for (DiagramError error : command.errors()) {
                errors.add(error.position() + ":" + error.type() + ":" + error.note());
            }
        }
        if (errors.isEmpty() && consistency != null) {
            errors.addAll(consistency);
        }
        DiagramReview review = new DiagramReview(
                null,
                command.taskId(),
                command.documentId(),
                diagram.diagramId(),
                auth.actor().user().accountId(),
                LocalDateTime.now(),
                Boolean.TRUE.equals(command.passed()) ? "通过" : "不通过",
                errors,
                round.roundId());
        adjudicationRepository.saveDiagramReview(review);
        if (!Boolean.TRUE.equals(command.passed())) {
            // FR-DIAG-11：审查不通过时把对应标注员的提交置为 RETURNED，
            // 使其可以继续保存草稿并重新提交；否则 SUBMITTED 会永久占住唯一槽位。
            String annotatorId = diagram.createdBy();
            boolean annotatorDiagram = !"ARBITER".equalsIgnoreCase(diagram.authorRole())
                    && annotatorId != null
                    && access.task().annotatorIds() != null
                    && access.task().annotatorIds().contains(annotatorId);
            if (annotatorDiagram) {
                String reason = errors.isEmpty()
                        ? "图示审查未通过" : "图示审查未通过：" + String.join("；", errors);
                List<Submission> submissions = annotationRepository.findSubmissionsByRound(
                        round.roundId(), annotatorId);
                for (int index = submissions.size() - 1; index >= 0; index--) {
                    Submission candidate = submissions.get(index);
                    if (candidate.status() == SubmissionStatus.SUBMITTED
                            || candidate.status() == SubmissionStatus.LOCKED) {
                        annotationRepository.updateSubmissionStatus(
                                candidate.submissionId(), SubmissionStatus.RETURNED,
                                reason, "图示审查不通过");
                        break;
                    }
                }
            }
            // FR-DIAG-11：图示错误项通知标注员修改。
            String detail = errors.isEmpty() ? "" : "：" + String.join("；", errors);
            notifyAnnotators(access.task(), "DIAGRAM_RETURNED", "图示审查未通过",
                    "任务《" + taskName(access.task()) + "》的图示审查未通过" + detail
                            + "定位：/annotate?taskId=" + command.taskId()
                            + "&documentId=" + command.documentId());
        }
        return AppResult.ok(null, List.of("确认最终版本"));
    }

    /** 任务参与方查看某篇文书的持久化图示审查记录（按时间升序）。 */
    @Transactional(readOnly = true)
    public AppResult<List<DiagramReviewView>> diagramReviews(
            String credential, String taskId, String documentId) {
        AuthAttempt auth = authenticate(credential, null, null);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (isBlank(taskId) || isBlank(documentId)) {
            return AppResult.fail("缺少任务或文书编号");
        }
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        if (!canReadTaskData(task, auth.actor().user())) {
            return AppResult.fail("无权查看该任务的图示审查");
        }
        List<DiagramReviewView> views = adjudicationRepository
                .findDiagramReviews(taskId, documentId).stream()
                .filter(Objects::nonNull)
                .map(review -> new DiagramReviewView(
                        review.reviewId(), review.diagramId(), review.reviewerId(),
                        review.reviewedAt(), review.result(), review.errors()))
                .toList();
        return AppResult.ok(views);
    }

    @Transactional(readOnly = true)
    public AppResult<FinalVersionView> finalVersion(String credential, FinalQuery query) {
        AuthAttempt auth = authenticate(credential, null, null);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        AnnotationTask task = taskRepository.findById(query.taskId()).orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        LoginUser user = auth.actor().user();
        if (!canReadTaskData(task, user)) {
            return AppResult.fail("当前身份不能查看最终版本");
        }
        TaskRound round = currentRound(task, query.documentId(), null);
        Optional<FinalVersion> version = round == null
                ? Optional.empty()
                : adjudicationRepository.findFinalVersionByRound(round.roundId(), VersionType.FINAL);
        if (version.isEmpty()) {
            version = adjudicationRepository.findFinalVersion(query.taskId(), query.documentId(), VersionType.FINAL);
        }
        if (version.isEmpty()) {
            version = adjudicationRepository.findFinalVersion(query.taskId(), query.documentId());
        }
        if (version.isEmpty()) {
            return AppResult.fail("最终版本不存在");
        }
        FinalVersion value = version.get();
        FinalContentView content = new FinalContentView(
                value.roundId(),
                value.versionType() == null ? null : value.versionType().name(),
                value.cutVersionId(),
                value.elementVersionId(),
                value.relationVersionId(),
                value.diagramId());
        String confirmedBy = value.confirmedBy() == null ? null
                : accountRepository.findById(value.confirmedBy()).map(Account::name)
                        .orElse(value.confirmedBy());
        return AppResult.ok(new FinalVersionView(content, value.guideVersion(), confirmedBy,
                value.confirmedAt(), value.status()),
                ACTIONS.resolve(task.status(), user.identity()));
    }

    @Transactional(readOnly = true)
    public AppResult<FinalResultView> finalResult(String credential, String taskId, String documentId) {
        AuthAttempt auth = authenticate(credential, null, null);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        if (!canReadTaskData(task, auth.actor().user())) {
            return AppResult.fail("当前数据不能查看最终结果");
        }
        if (isBlank(documentId) || !taskDocumentIds(task).contains(documentId)) {
            return AppResult.fail("文书不属于当前任务");
        }
        TaskRound round = latestResultRound(task, documentId);
        List<Element> elements = new ArrayList<>();
        List<Relation> relations = new ArrayList<>();
        List<Map<String, Object>> diagram = new ArrayList<>();
        if (round != null) {
            CutVersion cut = unifiedCutFor(task, round, documentId);
            List<Submission> submissions = validSubmissions(
                    annotationRepository.findSubmissionsByRound(round.roundId(), null));
            FinalAnnotationComposer.Result composed = cut == null ? null
                    : finalAnnotationComposer.compose(cut, documentText(documentId), submissions,
                            new ArrayList<>(decisionsOf(round.roundId()).values()));
            if (composed != null) {
                elements = new ArrayList<>(composed.snapshot().elements());
                relations = new ArrayList<>(composed.snapshot().relations());
                diagram = new ArrayList<>(composed.diagram() == null ? List.of() : composed.diagram());
            }
        }
        String confirmedBy = null;
        LocalDateTime confirmedAt = null;
        boolean finalVersionReady = false;
        Optional<FinalVersion> finalVersion = adjudicationRepository.findFinalVersion(
                taskId, documentId, VersionType.FINAL);
        if (finalVersion.isEmpty()) {
            finalVersion = adjudicationRepository.findFinalVersion(taskId, documentId);
        }
        if (finalVersion.isPresent()) {
            FinalVersion value = finalVersion.get();
            finalVersionReady = true;
            confirmedAt = value.confirmedAt();
            if (!isBlank(value.confirmedBy())) {
                confirmedBy = accountRepository.findById(value.confirmedBy())
                        .map(Account::name).filter(name -> !isBlank(name)).orElse(value.confirmedBy());
            }
            if (!isBlank(value.elementVersionId())) {
                List<Element> savedElements = annotationRepository.findElementsByVersion(value.elementVersionId());
                if (savedElements != null && !savedElements.isEmpty()) {
                    elements = new ArrayList<>(savedElements);
                }
            }
            if (!isBlank(value.relationVersionId())) {
                List<Relation> savedRelations = annotationRepository.findRelationsByVersion(value.relationVersionId());
                if (savedRelations != null && !savedRelations.isEmpty()) {
                    relations = new ArrayList<>(savedRelations);
                }
            }
            if (!isBlank(value.diagramId())) {
                Diagram savedDiagram = annotationRepository.findDiagram(value.diagramId()).orElse(null);
                if (savedDiagram != null) {
                    List<Map<String, Object>> parsed = isBlank(savedDiagram.layout())
                            ? List.of() : payloadAdapter.listFromJson(savedDiagram.layout());
                    if (parsed != null && !parsed.isEmpty()) {
                        diagram = new ArrayList<>(parsed);
                    }
                }
            }
        }
        List<Map<String, Object>> segments = new ArrayList<>();
        for (Element element : elements) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", !isBlank(element.paragraph()) ? element.paragraph() : element.elementId());
            row.put("elementId", element.elementId());
            row.put("text", element.content());
            row.put("type", element.typeCode());
            row.put("subtype", element.subtype());
            row.put("proposition", element.proposition());
            row.put("difficultQuestion", element.difficultQuestion());
            row.put("start", element.startOffset());
            row.put("end", element.endOffset());
            row.put("reason", element.reason());
            segments.add(row);
        }
        List<Map<String, Object>> relationRows = new ArrayList<>();
        for (Relation relation : relations) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", !isBlank(relation.relationNo()) ? relation.relationNo() : relation.relationId());
            row.put("relationId", relation.relationId());
            row.put("type", relation.type());
            row.put("members", relation.elementIds());
            row.put("formal", relation.formalExpression());
            row.put("direction", relation.direction());
            relationRows.add(row);
        }
        int diagramNodeCount = 0;
        int diagramRelationCount = 0;
        if (!diagram.isEmpty() && diagram.get(0) instanceof Map<?, ?>) {
            Map<?, ?> first = (Map<?, ?>) diagram.get(0);
            Object nodes = first.get("nodes");
            Object relNodes = first.get("relNodes");
            if (nodes instanceof List<?>) diagramNodeCount = ((List<?>) nodes).size();
            if (relNodes instanceof List<?>) diagramRelationCount = ((List<?>) relNodes).size();
        }
        String caseNo = documentRepository.findById(documentId)
                .map(Document::caseNo).orElse(null);
        return AppResult.ok(new FinalResultView(
                task.taskId(), task.name(), task.status() == null ? null : task.status().name(),
                task.guideVersion(), documentId, documentTitle(documentId), caseNo,
                documentText(documentId), confirmedBy, confirmedAt, finalVersionReady,
                elements.size(), relations.size(), diagramNodeCount, diagramRelationCount,
                segments, relationRows, diagram));
    }

    private TaskRound latestResultRound(AnnotationTask task, String documentId) {
        if (task == null || isBlank(documentId)) {
            return null;
        }
        List<TaskRound> rounds = new ArrayList<>(taskRepository.findRounds(task.taskId(), documentId));
        if (rounds.isEmpty()) {
            return null;
        }
        rounds.sort(Comparator
                .comparing((TaskRound round) -> round.openedAt() == null ? LocalDateTime.MIN : round.openedAt())
                .thenComparingInt(TaskRound::sequence));
        return rounds.get(rounds.size() - 1);
    }

    @Transactional
    public AppResult<Void> finalConfirm(String credential, FinalConfirmCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, FINAL_REVIEWER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command == null || isBlank(command.taskId())) {
            return AppResult.fail("缺少任务编号");
        }
        // SEC-07：单文书入口不能再直接把整个任务置为 CONFIRMED。
        // 统一复用任务级确认，逐篇校验全部文书（结构化/裁定/图示/切口）后才落库。
        return finalConfirmTask(credential, new FinalConfirmTaskCommand(command.taskId()));
    }

    @Transactional(readOnly = true)
    public AppResult<FinalReadinessView> finalReadiness(String credential, String taskId) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, FINAL_REVIEWER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (isBlank(taskId)) {
            return AppResult.fail("缺少任务编号");
        }
        TaskAccess access = finalReviewerTask(taskId, auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        return AppResult.ok(taskReadiness(access.task()).view());
    }

    @Transactional
    public AppResult<UnifiedCutView> unifiedCut(String credential, UnifiedCutCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command == null || isBlank(command.taskId())) {
            return AppResult.fail("缺少任务编号");
        }
        if (isBlank(command.documentId())) {
            return AppResult.fail("缺少文书编号");
        }
        TaskAccess access = arbiterTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        AnnotationTask task = access.task();
        if (task.status() == TaskStatus.CONFIRMED) {
            return AppResult.fail(CONFIRMED_READONLY + "，不能重新生成统一切分");
        }
        if (!inArbitrationStage(task.status())) {
            return AppResult.fail("任务尚未进入裁定阶段");
        }
        if (!taskDocumentIds(task).contains(command.documentId())) {
            return AppResult.fail("该文书不属于当前任务");
        }
        TaskRound round = currentRound(task, command.documentId(), RoundType.CUTTING);
        if (round == null) {
            round = currentRound(task, command.documentId(), null);
        }
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        TaskWorkflow workflow = workflowOf(task);
        if (!workflow.cuttingRequired()) {
            return new AppResult<>(true, "当前任务不需要统一切分",
                    new UnifiedCutView(null, null, null), List.of("继续确认最终版本"));
        }
        CutVersion existing = annotationRepository.findCutVersionByRound(round.roundId(), null)
                .orElse(null);
        if (existing != null && round.type() == RoundType.CUTTING) {
            // 退回切分轮后裁定可能已调整：旧统一切分与当前裁定合成结果不一致时重新生成。
            List<Submission> currentSubmissions = validSubmissions(
                    annotationRepository.findSubmissionsByRound(round.roundId(), null));
            List<SourceCut> currentSources = availableCutSources(task, round, currentSubmissions);
            SourceCut previewSource = null;
            if (!currentSources.isEmpty()) {
                if (isBlank(command.sourceAnnotatorId())) {
                    previewSource = currentSources.get(0);
                } else {
                    for (SourceCut candidate : currentSources) {
                        if (command.sourceAnnotatorId().equals(candidate.annotatorId())) {
                            previewSource = candidate;
                            break;
                        }
                    }
                }
            }
            if (previewSource != null) {
                List<String> refreshedPoints = mergedCutPoints(
                        previewSource.version().cutPoints(), round,
                        decisionsOf(round.roundId()), command.documentId());
                if (!refreshedPoints.equals(copyList(existing.cutPoints()))) {
                    annotationRepository.deleteUnifiedCutVersion(round.roundId(), null);
                    existing = null;
                }
            }
        }
        if (existing != null) {
            // 幂等：统一切分已存在时直接返回成功，重复点击不会产生多份版本。
            // 若本轮冲突已全部裁定，补齐阶段推进（历史数据中统一切分可能早于提交裁定生成）。
            if (round.type() == RoundType.CUTTING) {
                tryAdvanceToStructured(task, auth.actor().user().accountId(),
                        LocalDateTime.now(), cuttingHighAgreement(round, command.documentId()));
            }
            // 同时尽量回填来源标注员，便于最终确认页展示“采用谁的结果”。
            SourceCut matched = matchingSource(task, round, existing);
            return new AppResult<>(true, "统一切分已存在",
                    new UnifiedCutView(
                            matched == null ? null : matched.annotatorId(),
                            matched == null ? null : accountName(matched.annotatorId()),
                            existing.versionId()),
                    List.of("继续确认最终版本"));
        }
        if (round.type() == RoundType.STRUCTURED) {
            CutVersion inherited = unifiedCutFor(task, round, command.documentId());
            if (inherited != null) {
                SourceCut matched = matchingSource(task, round, inherited);
                return new AppResult<>(true, "统一切分已存在",
                        new UnifiedCutView(
                                matched == null ? null : matched.annotatorId(),
                                matched == null ? null : accountName(matched.annotatorId()),
                                inherited.versionId()),
                        List.of("继续确认最终版本"));
            }
        }
        List<Submission> submissions = validSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null));
        List<SourceCut> sources = availableCutSources(task, round, submissions);
        if (sources.isEmpty()) {
            return AppResult.fail("本轮没有可用于统一切分的提交或切分版本");
        }
        String requested = command.sourceAnnotatorId();
        SourceCut source = null;
        if (isBlank(requested)) {
            source = sources.get(0);
        } else {
            for (SourceCut candidate : sources) {
                if (requested.equals(candidate.annotatorId())) {
                    source = candidate;
                    break;
                }
            }
            if (source == null) {
                return AppResult.fail("该标注员没有可用于统一切分的提交或切分版本。可选来源："
                        + sourceNames(sources));
            }
        }
        CutVersion sourceVersion = source.version();
        Map<String, AdjudicationRecord> decisions = decisionsOf(round.roundId());
        boolean highAgreement = false;
        if (round.type() == RoundType.CUTTING && workflow.arbitrationRequired()) {
            List<PairAgreement> pairs = pairAgreements(submissions, command.documentId());
            // FR-ADJ-06：任意一对都超过 80% 时可按四项原则直接确认统一切分；
            // 只要有一对不超过 80%，必须逐条裁定切分冲突。
            highAgreement = !pairs.isEmpty()
                    && pairs.stream().allMatch(pair -> pair.agreement() > 80.0);
            if (!highAgreement) {
                Set<String> conflictIds;
                try {
                    conflictIds = currentConflictIds(round, command.documentId());
                } catch (RuntimeException ignored) {
                    conflictIds = Set.of();
                }
                for (String conflictId : conflictIds) {
                    if (!effectiveDecision(decisions.get(conflictId))) {
                        return AppResult.fail("还有未裁定的切分冲突，请先完成裁定");
                    }
                }
            }
        }
        List<String> mergedPoints = mergedCutPoints(
                sourceVersion.cutPoints(), round, decisions, command.documentId());
        boolean cutChanged = !mergedPoints.equals(copyList(sourceVersion.cutPoints()));
        List<String> paragraphIds = cutChanged
                ? java.util.stream.IntStream.rangeClosed(1, mergedPoints.size() + 1)
                        .mapToObj(index -> "P" + index).toList()
                : copyList(sourceVersion.paragraphIds());
        CutVersion unified = new CutVersion(
                null,
                command.taskId(),
                command.documentId(),
                null,
                round.type(),
                round.roundId(),
                mergedPoints,
                paragraphIds,
                LocalDateTime.now());
        String unifiedId;
        try {
            unifiedId = annotationRepository.saveCutVersion(unified);
        } catch (DataConflictException conflict) {
            CutVersion raced = annotationRepository.findCutVersionByRound(round.roundId(), null)
                    .orElse(null);
            if (raced != null) {
                tryAdvanceToStructured(task, auth.actor().user().accountId(),
                        LocalDateTime.now(), highAgreement);
                return new AppResult<>(true, "统一切分已存在",
                        new UnifiedCutView(source.annotatorId(),
                                accountName(source.annotatorId()), raced.versionId()),
                        List.of("继续确认最终版本"));
            }
            return AppResult.fail(conflict.getMessage());
        }
        tryAdvanceToStructured(task, auth.actor().user().accountId(), LocalDateTime.now(),
                highAgreement);
        return AppResult.ok(new UnifiedCutView(
                source.annotatorId(), accountName(source.annotatorId()), unifiedId),
                List.of("继续确认最终版本"));
    }

    /**
     * 按切分轮的有效裁定结果合成统一切分：以选中来源为底稿，
     * 采纳某段的裁定补上该段边界，采纳更大区间的裁定移除区间内多余边界。
     */
    private List<String> mergedCutPoints(List<String> sourcePoints, TaskRound round,
                                         Map<String, AdjudicationRecord> decisions,
                                         String documentId) {
        List<String> source = copyList(sourcePoints);
        if (round == null || round.type() != RoundType.CUTTING || source.isEmpty() || decisions.isEmpty()) {
            return source;
        }
        Set<String> currentConflicts;
        try {
            currentConflicts = currentConflictIds(round, documentId);
        } catch (RuntimeException failure) {
            return source;
        }
        if (currentConflicts.isEmpty()) {
            return source;
        }
        java.util.TreeMap<Integer, String> points = new java.util.TreeMap<>();
        for (String value : source) {
            int offset = cutOffset(value, Integer.MAX_VALUE);
            points.put(offset, String.valueOf(offset));
        }
        String text = documentText(documentId);
        int max = text == null ? Integer.MAX_VALUE : text.length();
        java.util.regex.Pattern range = java.util.regex.Pattern.compile("\\[(\\d+),(\\d+)\\)");
        boolean changed = false;
        for (AdjudicationRecord decision : decisions.values()) {
            if (!effectiveDecision(decision) || decision.conflictId() == null
                    || !decision.conflictId().startsWith("i-")
                    || !currentConflicts.contains(decision.conflictId())) {
                continue;
            }
            String[] parts = decision.conflictId().split("-");
            if (parts.length < 4) {
                continue;
            }
            int blockStart;
            int blockEnd;
            try {
                blockStart = Integer.parseInt(parts[1]);
                blockEnd = Integer.parseInt(parts[2]);
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (blockStart < 0 || blockEnd <= blockStart || blockEnd > max) {
                continue;
            }
            int chosenStart;
            int chosenEnd;
            Integer storedStart = decision.targetStart();
            Integer storedEnd = decision.targetEnd();
            if (storedStart != null && storedEnd != null && storedEnd > storedStart) {
                chosenStart = storedStart;
                chosenEnd = storedEnd;
            } else {
                java.util.regex.Matcher matcher = range.matcher(
                        decision.result() == null ? "" : decision.result());
                if (!matcher.find()) {
                    continue;
                }
                try {
                    chosenStart = Integer.parseInt(matcher.group(1));
                    chosenEnd = Integer.parseInt(matcher.group(2));
                } catch (NumberFormatException ignored) {
                    continue;
                }
            }
            // 只能在该冲突块内部调整边界，禁止用客户端自造的区间向统一切分注入切分点。
            if (chosenStart < blockStart || chosenEnd > blockEnd || chosenEnd <= chosenStart) {
                continue;
            }
            boolean coversBlock = chosenStart <= blockStart && chosenEnd >= blockEnd;
            if (coversBlock) {
                points.subMap(blockStart, false, blockEnd, false).clear();
                changed = true;
                continue;
            }
            if (chosenStart > blockStart) {
                points.put(chosenStart, String.valueOf(chosenStart));
                changed = true;
            }
            if (chosenEnd < blockEnd) {
                points.put(chosenEnd, String.valueOf(chosenEnd));
                changed = true;
            }
            points.subMap(chosenStart, false, chosenEnd, false).clear();
        }
        return changed ? new ArrayList<>(points.values()) : source;
    }

    /** 统一切分的可选来源：有有效提交或已有切分版本，且能解析出切分点。 */
    private List<SourceCut> availableCutSources(
            AnnotationTask task, TaskRound round, List<Submission> submissions) {
        List<SourceCut> sources = new ArrayList<>();
        for (String annotatorId : taskAnnotatorIds(task)) {
            CutVersion cut = annotationRepository.findCutVersionByRound(round.roundId(), annotatorId)
                    .orElse(null);
            if (cut == null) {
                Submission submission = findByAnnotator(submissions, annotatorId);
                if (submission != null) {
                    cut = cutFromSubmission(submission, round.type());
                }
            }
            if (cut != null && cut.cutPoints() != null && !cut.cutPoints().isEmpty()) {
                sources.add(new SourceCut(annotatorId, cut));
            }
        }
        if (sources.isEmpty()) {
            // 兼容历史任务缺少 annotatorIds 的场景：退回到实际有提交的标注员。
            for (Submission submission : submissions) {
                if (isBlank(submission.annotatorId())
                        || sources.stream().anyMatch(item -> submission.annotatorId().equals(item.annotatorId()))) {
                    continue;
                }
                CutVersion cut = annotationRepository.findCutVersionByRound(
                        round.roundId(), submission.annotatorId()).orElse(null);
                if (cut == null) {
                    cut = cutFromSubmission(submission, round.type());
                }
                if (cut != null && cut.cutPoints() != null && !cut.cutPoints().isEmpty()) {
                    sources.add(new SourceCut(submission.annotatorId(), cut));
                }
            }
        }
        return sources;
    }

    private SourceCut matchingSource(AnnotationTask task, TaskRound round, CutVersion unified) {
        if (unified == null) {
            return null;
        }
        List<TaskRound> candidates = new ArrayList<>();
        if (round != null) {
            candidates.add(round);
            if (!isBlank(round.documentId())) {
                List<TaskRound> all = new ArrayList<>(
                        taskRepository.findRounds(task.taskId(), round.documentId()));
                all.sort((left, right) -> {
                    int bySequence = Integer.compare(right.sequence(), left.sequence());
                    if (bySequence != 0) return bySequence;
                    if (left.openedAt() != null && right.openedAt() != null) {
                        return right.openedAt().compareTo(left.openedAt());
                    }
                    return 0;
                });
                for (TaskRound item : all) {
                    if (item != null && !item.roundId().equals(round.roundId())) {
                        candidates.add(item);
                    }
                }
            }
        }
        // 统一切分可能继承自上一轮（例如切分轮生成、结构化轮继续沿用），
        // 因此优先当前轮匹配，找不到时再按轮次倒序在历史轮次的标注员切分里匹配来源。
        for (TaskRound candidate : candidates) {
            for (String annotatorId : taskAnnotatorIds(task)) {
                CutVersion cut = annotationRepository.findCutVersionByRound(candidate.roundId(), annotatorId)
                        .orElse(null);
                if (cut != null && Objects.equals(cut.cutPoints(), unified.cutPoints())) {
                    return new SourceCut(annotatorId, cut);
                }
            }
        }
        return null;
    }

    private String sourceNames(List<SourceCut> sources) {
        return sources.stream()
                .map(source -> accountName(source.annotatorId()))
                .distinct()
                .collect(Collectors.joining("、"));
    }

    /**
     * 取当前轮可直接使用的统一切分；重开后的结构化轮没有自己的 cut_version，
     * 按 FR-TASK-10 回退到最近一次切分轮/结构化轮的统一版本。
     */
    private CutVersion unifiedCutFor(AnnotationTask task, TaskRound round, String documentId) {
        if (round == null) {
            return null;
        }
        CutVersion direct = annotationRepository.findCutVersionByRound(round.roundId(), null)
                .orElse(null);
        if (direct != null || round.type() != RoundType.STRUCTURED) {
            return direct;
        }
        List<TaskRound> rounds = new ArrayList<>(taskRepository.findRounds(task.taskId(), documentId));
        rounds.sort((left, right) -> Integer.compare(right.sequence(), left.sequence()));
        for (TaskRound candidate : rounds) {
            if (candidate.roundId().equals(round.roundId())) {
                continue;
            }
            CutVersion cut = annotationRepository.findCutVersionByRound(candidate.roundId(), null)
                    .orElse(null);
            if (cut != null && cut.cutPoints() != null && !cut.cutPoints().isEmpty()) {
                return cut;
            }
        }
        return null;
    }

    private static List<String> taskAnnotatorIds(AnnotationTask task) {
        if (task == null || task.annotatorIds() == null) {
            return List.of();
        }
        return task.annotatorIds().stream()
                .filter(id -> !isBlank(id))
                .distinct()
                .toList();
    }

    /**
     * 切分轮完成（冲突全部裁定或免仲裁）且统一切分已生成后，
     * 关闭切分轮、创建结构化轮，并推进到 CUTTING_CONFIRMED。
     * 结构化轮沿用统一切分，避免最终确认在结构化轮找不到切分版本。
     */
    private void tryAdvanceToStructured(
            AnnotationTask task, String operatorId, LocalDateTime now, boolean highAgreement) {
        if (task == null || task.status() != TaskStatus.CUTTING_PENDING) {
            return;
        }
        TaskWorkflow workflow = task.workflow() == null
                ? TaskWorkflow.full() : task.workflow().normalized();
        if (!workflow.cuttingRequired()) {
            return;
        }
        List<String> documentIds = taskDocumentIds(task);
        if (documentIds.isEmpty()) {
            return;
        }
        Map<String, CutVersion> unifiedCuts = new LinkedHashMap<>();
        for (String documentId : documentIds) {
            TaskRound cut = roundPolicy.openRound(
                    taskRepository, task.taskId(), documentId, RoundType.CUTTING).orElse(null);
            if (cut == null) {
                return;
            }
            CutVersion unified = annotationRepository.findCutVersionByRound(
                    cut.roundId(), null).orElse(null);
            if (unified == null || unified.cutPoints() == null || unified.cutPoints().isEmpty()) {
                return;
            }
            if (workflow.arbitrationRequired() && !highAgreement) {
                Set<String> conflicts;
                try {
                    conflicts = currentConflictIds(cut, documentId);
                } catch (RuntimeException failure) {
                    return;
                }
                Map<String, AdjudicationRecord> decisions = decisionsOf(cut.roundId());
                for (String conflictId : conflicts) {
                    if (!effectiveDecision(decisions.get(conflictId))) {
                        return;
                    }
                }
            }
            unifiedCuts.put(documentId, unified);
        }
        // 关闭切分轮/开启结构化轮/推进任务状态统一交给 TaskLifecycleService，
        // 保证裁定链路与任务生命周期使用同一套轮次规则。
        Map<String, String> opened = taskLifecycleService.advanceStage(
                task, RoundType.STRUCTURED, TaskStatus.CUTTING_CONFIRMED, operatorId, now);
        if (opened.isEmpty()) {
            return;
        }
        for (Map.Entry<String, String> entry : opened.entrySet()) {
            CutVersion unified = unifiedCuts.get(entry.getKey());
            if (unified == null) {
                continue;
            }
            if (!annotationRepository.findCutVersionByRound(entry.getValue(), null).isPresent()) {
                annotationRepository.saveCutVersion(new CutVersion(
                        null, task.taskId(), entry.getKey(), null,
                        RoundType.STRUCTURED, entry.getValue(),
                        copyList(unified.cutPoints()),
                        copyList(unified.paragraphIds()),
                        now));
            }
            seedStructuredDrafts(task, entry.getKey(), entry.getValue(), unified, now);
        }
    }

    /**
     * 结构化轮开始前，用统一切分为每位标注员铺一份草稿，保证他们只标要素/关系/图示，
     * 而不是在结构化轮重新切分。切分本身仍由裁定链路锁定。
     */
    private void seedStructuredDrafts(AnnotationTask task, String documentId, String roundId,
                                      CutVersion unified, LocalDateTime now) {
        List<Map<String, Object>> segments = segmentsFromUnifiedCut(unified, documentId);
        if (segments.isEmpty() || task.annotatorIds() == null) {
            return;
        }
        String segmentsJson = payloadAdapter.listToJson(segments);
        for (String annotatorId : taskAnnotatorIds(task)) {
            try {
                annotationRepository.saveDraft(new Draft(
                        task.taskId(), documentId, annotatorId, roundId,
                        "[]", segmentsJson, "[]", "[]", now));
            } catch (DataConflictException ignored) {
                // 结构化轮已关闭等极端并发场景：不影响裁定主流程。
            }
        }
    }

    private List<Map<String, Object>> segmentsFromUnifiedCut(CutVersion unified, String documentId) {
        if (unified == null || unified.cutPoints() == null || unified.cutPoints().isEmpty()) {
            return List.of();
        }
        String text = documentText(documentId);
        if (isBlank(text)) {
            return List.of();
        }
        List<String> points = unified.cutPoints();
        List<String> ids = unified.paragraphIds() == null ? List.of() : unified.paragraphIds();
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

    private Map<String, AdjudicationRecord> decisionsOf(String roundId) {
        Map<String, AdjudicationRecord> decisions = new LinkedHashMap<>();
        List<AdjudicationRecord> records = adjudicationRepository.findDecisionsByRound(roundId);
        if (records != null) {
            for (AdjudicationRecord record : records) {
                if (record != null) {
                    decisions.putIfAbsent(record.conflictId(), record);
                }
            }
        }
        return decisions;
    }

    /** 当前轮次真实存在的冲突键（含区间行与关系行），用于最终确认门禁。 */
    private Set<String> currentConflictIds(TaskRound round, String documentId) {
        List<Submission> submissions = validSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null));
        if (submissions.size() < 2) {
            return Set.of();
        }
        String documentText = documentText(documentId);
        List<IntervalAnnotation> annotations = new ArrayList<>();
        List<ParsedSubmission> parsedSubmissions = new ArrayList<>();
        for (Submission submission : submissions) {
            AnnotationContent content;
            try {
                content = isBlank(submission.content())
                        ? payloadAdapter.empty()
                        : payloadAdapter.fromStorageJson(submission.content());
            } catch (RuntimeException ignored) {
                content = payloadAdapter.empty();
            }
            IntervalAnnotationExtractor.Extraction extraction =
                    IntervalAnnotationExtractor.analyze(
                            submission.annotatorId(),
                            accountName(submission.annotatorId()),
                            content,
                            documentText);
            annotations.add(extraction.annotation());
            parsedSubmissions.add(new ParsedSubmission(
                    submission, content, extraction.annotation(), extraction.elementsById()));
        }
        IntervalResult result = intervalRule.analyze(annotations, documentText);
        Set<String> conflictIds = new LinkedHashSet<>();
        for (IntervalBlock block : result.blocks()) {
            conflictIds.add("i-" + block.start() + "-" + block.end());
        }
        for (IntervalConflict conflict : relationConflicts(
                parsedSubmissions, documentText, Map.of(), new HashSet<>(conflictIds), Map.of())) {
            conflictIds.add(conflict.conflictId());
        }
        return conflictIds;
    }

    private static String conflictKind(DecideCommand command, TaskRound round) {
        if (!isBlank(command.conflictKind())) {
            return command.conflictKind().trim().toUpperCase();
        }
        if (command.differenceType() != null && command.differenceType().contains("关系")) {
            return "RELATION";
        }
        return round != null && round.type() == RoundType.CUTTING ? "CUTTING" : "ELEMENT";
    }

    private static Integer targetStart(DecideCommand command) {
        if (command.targetStart() != null) {
            return command.targetStart();
        }
        int[] range = ExpertQuestionReadModel.parseRange(command.conflictId());
        return range == null ? null : range[0];
    }

    private static Integer targetEnd(DecideCommand command) {
        if (command.targetEnd() != null) {
            return command.targetEnd();
        }
        int[] range = ExpertQuestionReadModel.parseRange(command.conflictId());
        return range == null ? null : range[1];
    }

    /** “提交专家”只是把冲突挂起，不能算已裁定。 */
    private static boolean effectiveDecision(AdjudicationRecord decision) {
        if (decision == null || isBlank(decision.result())) {
            return false;
        }
        // 兼容旧版“提交专家”挂起记录：只有尚未关联专家回复的挂起占位才不算有效裁定。
        // 专家回复后仲裁员采用专家意见形成的正式裁定（如“采用专家：…”）必须视为有效。
        if (isBlank(decision.expertReplyId()) && expertSuspended(decision)) {
            return false;
        }
        return true;
    }

    @Transactional
    public AppResult<Void> finalConfirmTask(String credential, FinalConfirmTaskCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, FINAL_REVIEWER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command == null || isBlank(command.taskId())) {
            return AppResult.fail("缺少任务编号");
        }
        TaskAccess access = finalReviewerTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        AnnotationTask task = access.task();
        if (task.status() == TaskStatus.CONFIRMED) {
            return AppResult.fail("任务已确认");
        }
        if (task.status() != TaskStatus.STRUCTURED_PENDING) {
            return AppResult.fail("请先完成标注并处理标注冲突");
        }
        List<String> documentIds = taskDocumentIds(task);
        if (documentIds.isEmpty()) {
            return AppResult.fail("任务没有需要确认的文书");
        }
        // 任务级确认本身负责生成每篇文书的最终版本，因此前置检查不把
        // “最终版本尚未生成”当作阻塞项；只读的 final-readiness 仍会返回该状态用于展示。
        TaskReadiness readiness = taskReadiness(task);
        List<String> failures = new ArrayList<>();
        for (DocumentReadiness item : readiness.documents()) {
            List<String> blockers = prerequisiteBlockers(item.view());
            if (!blockers.isEmpty()) {
                failures.add(item.view().documentTitle() + "：" + String.join("、", blockers));
            }
        }
        if (!failures.isEmpty()) {
            return AppResult.fail("存在未完成项：" + String.join("；", failures));
        }
        // 必须实际处于“待最终确认”阶段：当前结构化轮仍开放、本轮裁定已提交、全员有效提交。
        for (String documentId : documentIds) {
            TaskRound structuredRound = roundPolicy.openRound(
                    taskRepository, task.taskId(), documentId, RoundType.STRUCTURED).orElse(null);
            if (structuredRound == null) {
                return AppResult.fail("当前没有进行中的结构化标注轮次，不能确认最终版本");
            }
            if (!taskRepository.isRoundSubmitted(structuredRound.roundId())) {
                return AppResult.fail("本轮标注裁定尚未提交，不能确认最终版本");
            }
            if (!allAnnotatorsSubmitted(task, structuredRound)) {
                return AppResult.fail("本轮尚有标注员未提交或提交已被退回，暂不能确认最终版本");
            }
        }
        TaskStateSnapshot snapshot = stateResolver.resolve(task);
        if (snapshot.phase() != TaskPhase.FINAL_CONFIRM_PENDING) {
            return AppResult.fail("当前阶段不能确认最终版本，请先完成图示审查等前置步骤");
        }
        boolean hasContent = command.content() != null && !command.content().isEmpty();
        if (hasContent && documentIds.size() != 1) {
            return AppResult.fail("直接编辑确认仅支持单文书任务");
        }
        LocalDateTime now = LocalDateTime.now();
        String confirmerId = auth.actor().user().accountId();
        String reason;
        if (hasContent) {
            String documentId = documentIds.get(0);
            FinalContentParse parsed = parseFinalContentEdit(command, documentId);
            if (parsed.error() != null) {
                return AppResult.fail(parsed.error());
            }
            DocumentReadiness item = readiness.documents().get(0);
            TaskRound round = item.round();
            if (round == null) {
                return AppResult.fail("当前轮次不存在");
            }
            adjudicationRepository.deleteFinalVersions(task.taskId(), documentId, VersionType.FINAL);
            reason = saveEditedFinalVersion(task, documentId, round, confirmerId, now,
                    parsed.edit(), command.diagram());
        } else {
            for (DocumentReadiness item : readiness.documents()) {
                adjudicationRepository.deleteFinalVersions(task.taskId(), item.view().documentId(), VersionType.FINAL);
            }
            for (DocumentReadiness item : readiness.documents()) {
                CutVersion unifiedCut = unifiedCutFor(task, item.round(), item.view().documentId());
                saveFinalVersion(task, item.view().documentId(), item.round(), unifiedCut,
                        confirmerId, now, command.diagram());
            }
            reason = "最终确认：按当前合成结果生成最终版本";
        }
        adjudicationRepository.confirmTask(command.taskId(), confirmerId, now);
        // 最终确认后关闭全部开放轮次；最终版本读取已不再依赖 open 轮，历史产物仍可查。
        taskLifecycleService.closeAllRounds(task);
        taskRepository.saveChangeLog(new TaskChangeLog(
                task.taskId(), confirmerId, now,
                hasContent ? "FINAL_EDIT_CONFIRM" : "FINAL_CONFIRM",
                task.status(), TaskStatus.CONFIRMED, reason));
        // FR-ADJ-13：确认最终版本后通知任务管理者和标注员。
        List<String> receivers = new ArrayList<>(safeIds(task.annotatorIds()));
        if (task.publisherId() != null && !task.publisherId().isBlank()) {
            receivers.add(task.publisherId());
        }
        String confirmedDocumentId = taskDocumentIds(task).isEmpty()
                ? task.documentId() : taskDocumentIds(task).get(0);
        eventPublisher.publishEvent(new DomainNotificationEvent(receivers, "TASK_CONFIRMED",
                "最终版本已确认",
                "任务《" + taskName(task) + "》已确认最终版本，可查看或导出。定位：/task/progress?taskId="
                        + command.taskId()
                        + (isBlank(confirmedDocumentId) ? "" : "&documentId=" + confirmedDocumentId),
                false));
        return AppResult.ok(null,
                ACTIONS.resolve(TaskStatus.CONFIRMED, IdentityType.ARBITER));
    }

    private FinalContentParse parseFinalContentEdit(FinalConfirmTaskCommand command, String documentId) {
        Map<String, Object> content = command.content();
        Object rawSegments = content.get("segments");
        if (!(rawSegments instanceof List<?> segmentList) || segmentList.isEmpty()) {
            return new FinalContentParse(null, "最终内容缺少分段");
        }
        List<FinalSegment> segments = new ArrayList<>();
        Set<String> segmentIds = new LinkedHashSet<>();
        StringBuilder concatenated = new StringBuilder();
        int offset = 0;
        for (Object raw : segmentList) {
            if (!(raw instanceof Map<?, ?> map)) {
                return new FinalContentParse(null, "分段格式不正确");
            }
            String id = stringOf(map.get("id")).trim();
            if (id.isEmpty()) {
                return new FinalContentParse(null, "分段编号不能为空");
            }
            if (!segmentIds.add(id)) {
                return new FinalContentParse(null, "分段编号重复：" + id);
            }
            Object rawText = map.get("text");
            String text = rawText == null ? "" : String.valueOf(rawText);
            String type = stringOf(map.get("type")).trim();
            String subtype = stringOf(map.get("subtype")).trim();
            String reason = stringOf(map.get("reason")).trim();
            String difficultQuestion = stringOf(map.get("difficultQuestion")).trim();
            boolean proposition = booleanOf(map.get("proposition"), isPropositionType(type));
            int start = offset;
            int end = start + text.length();
            offset = end;
            segments.add(new FinalSegment(id, text, type, subtype, proposition, reason,
                    difficultQuestion, start, end));
            concatenated.append(text);
        }
        String documentText = documentText(documentId);
        if (!normalizeLineEndings(concatenated.toString())
                .equals(normalizeLineEndings(documentText == null ? "" : documentText))) {
            return new FinalContentParse(null, "分段文本与文书原文不一致，最终确认不能修改原文内容");
        }
        List<Map<?, ?>> relationMaps = new ArrayList<>();
        Object rawRelations = content.get("relations");
        if (rawRelations != null) {
            if (!(rawRelations instanceof List<?> relations)) {
                return new FinalContentParse(null, "关系列表格式不正确");
            }
            for (Object raw : relations) {
                if (raw == null) {
                    continue;
                }
                if (!(raw instanceof Map<?, ?> map)) {
                    return new FinalContentParse(null, "关系格式不正确");
                }
                relationMaps.add(map);
            }
        }
        List<String> generatedRelationIds = new ArrayList<>();
        Set<String> relationIds = new LinkedHashSet<>();
        for (int index = 0; index < relationMaps.size(); index++) {
            Map<?, ?> map = relationMaps.get(index);
            String id = stringOf(map.get("id")).trim();
            if (id.isEmpty()) {
                id = "R" + (index + 1);
            }
            if (!relationIds.add(id)) {
                return new FinalContentParse(null, "关系编号重复：" + id);
            }
            generatedRelationIds.add(id);
        }
        Set<String> validMemberIds = new LinkedHashSet<>(segmentIds);
        validMemberIds.addAll(relationIds);
        List<FinalRelation> relations = new ArrayList<>();
        for (int index = 0; index < relationMaps.size(); index++) {
            Map<?, ?> map = relationMaps.get(index);
            String id = generatedRelationIds.get(index);
            String type = stringOf(map.get("type")).trim();
            if (type.isEmpty()) {
                return new FinalContentParse(null, "关系缺少类型");
            }
            List<String> members = new ArrayList<>();
            Object rawMembers = map.get("members");
            if (rawMembers instanceof List<?> memberList) {
                for (Object rawMember : memberList) {
                    String member = stringOf(rawMember).trim();
                    if (!member.isEmpty() && !members.contains(member)) {
                        members.add(member);
                    }
                }
            }
            if (members.size() < 2) {
                return new FinalContentParse(null, "关系至少需要两个成员");
            }
            for (String member : members) {
                if (!validMemberIds.contains(member)) {
                    return new FinalContentParse(null, "关系成员不存在：" + member);
                }
            }
            String formal = stringOf(map.get("formal")).trim();
            if (formal.isEmpty()) {
                formal = type + "(" + String.join(", ", members) + ")";
            }
            String direction = stringOf(map.get("direction")).trim();
            Integer nesting = intOf(map.get("nestingLevel"));
            relations.add(new FinalRelation(id, type, members, formal, direction,
                    nesting == null ? 0 : nesting));
        }
        List<Map<String, Object>> diagram = new ArrayList<>();
        Object rawDiagram = content.get("diagram");
        if (rawDiagram instanceof List<?> diagramList) {
            for (Object entry : diagramList) {
                if (entry instanceof Map<?, ?> map) {
                    diagram.add(stringKeyMap(map));
                }
            }
        }
        return new FinalContentParse(
                new FinalContentEdit(segments, relations, diagram, segmentIds), null);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> stringKeyMap(Map<?, ?> source) {
        Map<String, Object> target = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                target.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        return target;
    }

    private String saveEditedFinalVersion(
            AnnotationTask task, String documentId, TaskRound round,
            String confirmerId, LocalDateTime now, FinalContentEdit edit,
            List<Map<String, Object>> commandDiagram) {
        CutVersion oldCut = unifiedCutFor(task, round, documentId);
        List<Submission> submissions = validSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null));
        FinalAnnotationComposer.Result oldComposed = oldCut == null ? null
                : finalAnnotationComposer.compose(oldCut, documentText(documentId), submissions,
                        new ArrayList<>(decisionsOf(round.roundId()).values()));

        List<String> cutPoints = new ArrayList<>();
        List<String> paragraphIds = new ArrayList<>();
        List<Element> elements = new ArrayList<>();
        for (int index = 0; index < edit.segments().size(); index++) {
            FinalSegment segment = edit.segments().get(index);
            paragraphIds.add(segment.id());
            if (index < edit.segments().size() - 1) {
                cutPoints.add(String.valueOf(segment.end()));
            }
            elements.add(new Element(
                    segment.id(), null, null, segment.id(),
                    segment.type(), segment.subtype(), index + 1,
                    segment.start(), segment.end(), segment.proposition(),
                    segment.difficultQuestion(), segment.text(), segment.reason()));
        }
        String cutVersionId = annotationRepository.saveCutVersion(new CutVersion(
                null, task.taskId(), documentId, null, RoundType.STRUCTURED,
                round.roundId(), cutPoints, paragraphIds, now));
        String elementVersionId = annotationRepository.saveElements(cutVersionId, elements);
        List<Relation> relations = edit.relations().stream()
                .map(relation -> new Relation(
                        relation.id(), elementVersionId, relation.id(), relation.type(),
                        relation.members(), relation.direction(), relation.formal(),
                        relation.nestingLevel()))
                .toList();
        String relationVersionId = annotationRepository.saveRelations(elementVersionId, relations);

        List<Map<String, Object>> diagramList = edit.diagram() != null && !edit.diagram().isEmpty()
                ? edit.diagram()
                : (commandDiagram == null ? List.of() : commandDiagram);
        boolean diagramProvided = diagramList != null && !diagramList.isEmpty();
        AnnotationVersionChainBuilder.DiagramTemplate template = null;
        if (diagramProvided) {
            template = AnnotationVersionChainBuilder.diagramOf(
                    new AnnotationContent(List.of(), List.of(), List.of(), diagramList),
                    payloadAdapter);
        }
        if (template == null || (!diagramProvided && template.empty())) {
            Diagram authoritative = annotationRepository.findAuthoritativeDiagram(round.roundId()).orElse(null);
            if (authoritative != null && !isBlank(authoritative.layout())) {
                List<Map<String, Object>> layout = payloadAdapter.listFromJson(authoritative.layout());
                if (layout != null && !layout.isEmpty()) {
                    template = AnnotationVersionChainBuilder.diagramOf(
                            new AnnotationContent(List.of(), List.of(), List.of(), layout),
                            payloadAdapter);
                }
            }
            if ((template == null || template.empty()) && oldComposed != null
                    && oldComposed.diagram() != null && !oldComposed.diagram().isEmpty()) {
                template = AnnotationVersionChainBuilder.diagramOf(
                        new AnnotationContent(List.of(), List.of(), List.of(), oldComposed.diagram()),
                        payloadAdapter);
            }
        }
        if (template == null && diagramProvided) {
            template = AnnotationVersionChainBuilder.diagramOf(
                    new AnnotationContent(List.of(), List.of(), List.of(), diagramList),
                    payloadAdapter);
        }
        if (template == null) {
            template = new AnnotationVersionChainBuilder.DiagramTemplate(List.of(), List.of(), "[]");
        }
        String diagramId = annotationRepository.saveDiagram(new Diagram(
                null, relationVersionId, template.nodes(), template.edges(), template.layout(),
                1, null, confirmerId, now, round.roundId(), "ARBITER", true));
        adjudicationRepository.saveFinalVersion(new FinalVersion(
                null, task.taskId(), documentId, round.roundId(), VersionType.FINAL,
                cutVersionId, elementVersionId, relationVersionId, diagramId,
                task.guideVersion(), confirmerId, now, "CONFIRMED"));
        return summarizeFinalEdit(oldCut, oldComposed, cutPoints, elements, relations, template);
    }

    private String summarizeFinalEdit(
            CutVersion oldCut, FinalAnnotationComposer.Result oldComposed,
            List<String> newCutPoints, List<Element> newElements, List<Relation> newRelations,
            AnnotationVersionChainBuilder.DiagramTemplate newTemplate) {
        List<String> oldCutPoints = oldCut == null ? List.of() : copyList(oldCut.cutPoints());
        int cutChanges = listDiffCount(oldCutPoints, newCutPoints);
        List<Element> oldElements = oldComposed == null
                ? List.of() : oldComposed.snapshot().elements();
        int elementChanges = elementDiffCount(oldElements, newElements);
        List<Relation> oldRelations = oldComposed == null
                ? List.of() : oldComposed.snapshot().relations();
        int relationChanges = relationDiffCount(oldRelations, newRelations);
        List<Map<String, Object>> oldDiagram = oldComposed == null || oldComposed.diagram() == null
                ? List.of() : oldComposed.diagram();
        List<Map<String, Object>> newDiagram = newTemplate == null
                || newTemplate.layout() == null || newTemplate.layout().isBlank()
                ? List.of() : payloadAdapter.listFromJson(newTemplate.layout());
        int diagramChanges = Objects.equals(oldDiagram, newDiagram) ? 0 : 1;
        String summary = "最终确认前直接编辑并确认：切分变更 " + cutChanges + " 处，要素变更 "
                + elementChanges + " 处，关系变更 " + relationChanges + " 处，图示变更 "
                + diagramChanges + " 处";
        if (cutChanges + elementChanges + relationChanges + diagramChanges == 0) {
            return summary + "；内容与原合成结果一致";
        }
        return summary + "；已按编辑后的内容生成最终版本";
    }

    private static int listDiffCount(List<String> left, List<String> right) {
        int changes = 0;
        int size = Math.max(left == null ? 0 : left.size(), right == null ? 0 : right.size());
        for (int index = 0; index < size; index++) {
            String a = left != null && index < left.size() ? left.get(index) : null;
            String b = right != null && index < right.size() ? right.get(index) : null;
            if (!Objects.equals(a, b)) {
                changes++;
            }
        }
        return changes;
    }

    private static int elementDiffCount(List<Element> oldElements, List<Element> newElements) {
        Map<String, Element> oldById = new LinkedHashMap<>();
        if (oldElements != null) {
            for (Element element : oldElements) {
                if (element != null) {
                    oldById.put(element.elementId(), element);
                }
            }
        }
        Map<String, Element> newById = new LinkedHashMap<>();
        if (newElements != null) {
            for (Element element : newElements) {
                if (element != null) {
                    newById.put(element.elementId(), element);
                }
            }
        }
        int changes = 0;
        for (Map.Entry<String, Element> entry : oldById.entrySet()) {
            Element updated = newById.get(entry.getKey());
            if (updated == null || !sameElement(entry.getValue(), updated)) {
                changes++;
            }
        }
        for (String id : newById.keySet()) {
            if (!oldById.containsKey(id)) {
                changes++;
            }
        }
        return changes;
    }

    private static boolean sameElement(Element left, Element right) {
        return Objects.equals(left.paragraph(), right.paragraph())
                && Objects.equals(left.typeCode(), right.typeCode())
                && Objects.equals(left.subtype(), right.subtype())
                && left.sequence() == right.sequence()
                && left.startOffset() == right.startOffset()
                && left.endOffset() == right.endOffset()
                && left.proposition() == right.proposition()
                && Objects.equals(left.difficultQuestion(), right.difficultQuestion())
                && Objects.equals(left.content(), right.content())
                && Objects.equals(left.reason(), right.reason());
    }

    private static int relationDiffCount(List<Relation> oldRelations, List<Relation> newRelations) {
        Map<String, Relation> oldById = new LinkedHashMap<>();
        if (oldRelations != null) {
            for (Relation relation : oldRelations) {
                if (relation != null) {
                    oldById.put(relation.relationId(), relation);
                }
            }
        }
        Map<String, Relation> newById = new LinkedHashMap<>();
        if (newRelations != null) {
            for (Relation relation : newRelations) {
                if (relation != null) {
                    newById.put(relation.relationId(), relation);
                }
            }
        }
        int changes = 0;
        for (Map.Entry<String, Relation> entry : oldById.entrySet()) {
            Relation updated = newById.get(entry.getKey());
            if (updated == null || !sameRelation(entry.getValue(), updated)) {
                changes++;
            }
        }
        for (String id : newById.keySet()) {
            if (!oldById.containsKey(id)) {
                changes++;
            }
        }
        return changes;
    }

    private static boolean sameRelation(Relation left, Relation right) {
        return Objects.equals(left.relationNo(), right.relationNo())
                && Objects.equals(left.type(), right.type())
                && Objects.equals(left.elementIds(), right.elementIds())
                && Objects.equals(left.direction(), right.direction())
                && Objects.equals(left.formalExpression(), right.formalExpression())
                && left.nestingLevel() == right.nestingLevel();
    }

    private static String normalizeLineEndings(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static boolean isPropositionType(String type) {
        return type != null && Set.of(
                "SF", "GF", "SM", "GM", "SM-C", "GM-L", "GM-I", "GM-U", "GM-M", "GM-O")
                .contains(type);
    }

    private static boolean booleanOf(Object value, boolean fallback) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return fallback;
        }
        if ("true".equalsIgnoreCase(text) || "1".equals(text) || "是".equals(text)) {
            return true;
        }
        if ("false".equalsIgnoreCase(text) || "0".equals(text) || "否".equals(text)) {
            return false;
        }
        return fallback;
    }

    private TaskReadiness taskReadiness(AnnotationTask task) {
        TaskWorkflow workflow = workflowOf(task);
        List<DocumentReadiness> documents = new ArrayList<>();
        for (String documentId : taskDocumentIds(task)) {
            documents.add(documentReadiness(task, documentId, workflow));
        }
        boolean ready = !documents.isEmpty()
                && documents.stream()
                        .allMatch(item -> prerequisiteBlockers(item.view()).isEmpty());
        FinalReadinessView view = new FinalReadinessView(
                task.taskId(),
                task.name(),
                task.status() == null ? null : task.status().name(),
                workflow,
                documents.stream().map(DocumentReadiness::view).toList(),
                ready);
        return new TaskReadiness(view, documents);
    }

    private DocumentReadiness documentReadiness(
            AnnotationTask task, String documentId, TaskWorkflow workflow) {
        boolean cuttingRequired = workflow.cuttingRequired();
        boolean arbitrationRequired = workflow.arbitrationRequired();
        boolean diagramReviewRequired = workflow.diagramReviewRequired();
        boolean structuredRequired = workflow.structuredRequired();
        RoundType stage = roundPolicy.stageRoundType(task.status(), workflow);
        boolean unifiedCutReady = !cuttingRequired;
        String unifiedCutVersionId = null;
        String unifiedCutSourceAnnotatorId = null;
        String unifiedCutSourceName = null;
        boolean structuredReady = !structuredRequired;
        boolean arbitrationReady = !arbitrationRequired;
        boolean diagramReviewPassed = !diagramReviewRequired;
        boolean finalVersionReady = false;
        int decidedCount = 0;
        int undecidedCount = 0;
        List<String> blockers = new ArrayList<>();
        TaskRound round = currentRound(task, documentId, null);
        boolean confirmedOrClosedWithFinal = task.status() == TaskStatus.CONFIRMED
                || (round == null && adjudicationRepository.findFinalVersion(
                        task.taskId(), documentId, VersionType.FINAL).isPresent());
        if (confirmedOrClosedWithFinal) {
            // 确认后轮次已关闭，不能再按 open 轮判断；只认最终版本是否落库。
            Optional<FinalVersion> finalVersion = adjudicationRepository.findFinalVersion(
                    task.taskId(), documentId, VersionType.FINAL);
            if (finalVersion.isEmpty()) {
                finalVersion = adjudicationRepository.findFinalVersion(task.taskId(), documentId);
            }
            boolean confirmedReady = finalVersion.isPresent();
            List<String> confirmedBlockers = confirmedReady
                    ? List.of() : List.of("最终版本不存在");
            if (confirmedReady && cuttingRequired) {
                FinalVersion value = finalVersion.get();
                TaskRound finalRound = isBlank(value.roundId()) ? null
                        : taskRepository.findRound(value.roundId()).orElse(null);
                CutVersion unified = unifiedCutFor(task, finalRound, documentId);
                if (unified == null && !isBlank(value.cutVersionId())) {
                    unified = annotationRepository.findCutVersion(value.cutVersionId()).orElse(null);
                }
                unifiedCutReady = unified != null
                        && unified.cutPoints() != null
                        && !unified.cutPoints().isEmpty();
                if (unifiedCutReady) {
                    unifiedCutVersionId = unified.versionId();
                    SourceCut source = matchingSource(task, finalRound, unified);
                    if (source != null) {
                        unifiedCutSourceAnnotatorId = source.annotatorId();
                        unifiedCutSourceName = accountName(source.annotatorId());
                    }
                }
            }
            DocumentReadinessView view = new DocumentReadinessView(
                    documentId, documentTitle(documentId),
                    stage == null ? null : stage.name(),
                    cuttingRequired, unifiedCutReady, unifiedCutVersionId,
                    unifiedCutSourceAnnotatorId, unifiedCutSourceName,
                    true, arbitrationRequired, 0, 0, true,
                    diagramReviewRequired, true, confirmedReady,
                    List.copyOf(confirmedBlockers));
            return new DocumentReadiness(view, round);
        }
        if (round == null) {
            blockers.add("当前轮次不存在");
        } else {
            List<Submission> submissions = validSubmissions(
                    annotationRepository.findSubmissionsByRound(round.roundId(), null));
            if (submissions.isEmpty()) {
                blockers.add("本轮没有提交");
            }
            // 阶段标记来自 RoundPolicy；结构化轮必须有实际提交才算完成，
            // 避免“轮次存在但内容为空”被误判为 structuredReady。
            if (structuredRequired) {
                structuredReady = stage == RoundType.STRUCTURED
                        && round.type() == RoundType.STRUCTURED
                        && !submissions.isEmpty();
                if (!structuredReady) {
                    blockers.add("标注尚未完成");
                }
            }
            if (cuttingRequired) {
                CutVersion unifiedCut = unifiedCutFor(task, round, documentId);
                unifiedCutReady = unifiedCut != null
                        && unifiedCut.cutPoints() != null
                        && !unifiedCut.cutPoints().isEmpty();
                if (unifiedCutReady) {
                    unifiedCutVersionId = unifiedCut.versionId();
                    SourceCut source = matchingSource(task, round, unifiedCut);
                    if (source != null) {
                        unifiedCutSourceAnnotatorId = source.annotatorId();
                        unifiedCutSourceName = accountName(source.annotatorId());
                    }
                } else {
                    blockers.add("统一切分尚未确认");
                }
            }
            if (arbitrationRequired) {
                ArbitrationCheck arbitration = arbitrationCheck(task, submissions, round);
                decidedCount = arbitration.decidedCount();
                undecidedCount = arbitration.undecidedCount();
                arbitrationReady = arbitration.ready();
                if (!arbitrationReady) {
                    blockers.add("存在未裁定冲突");
                    if (arbitration.expertPendingCount() > 0) {
                        blockers.add("专家问题尚未回复");
                    }
                }
            }
            if (diagramReviewRequired) {
                List<DiagramReview> reviews = adjudicationRepository.findDiagramReviews(
                        task.taskId(), documentId).stream()
                        // 只认当前轮次的审查；历史 null 轮次记录按兼容数据处理。
                        .filter(review -> review.roundId() == null
                                || review.roundId().equals(round.roundId()))
                        .toList();
                boolean hasReviews = reviews != null && !reviews.isEmpty();
                // 退回后重新审查时只认最新一条，避免历史“通过”记录让审查条件失效。
                DiagramReview latest = latestReview(reviews);
                diagramReviewPassed = reviewPassed(latest);
                if (!diagramReviewPassed) {
                    blockers.add(hasReviews ? "图示审查未通过" : "图示尚未审查");
                }
            }
            finalVersionReady = finalVersionExists(task.taskId(), documentId, round.roundId());
            if (!finalVersionReady) {
                blockers.add(FINAL_VERSION_BLOCKER);
            }
        }
        DocumentReadinessView view = new DocumentReadinessView(
                documentId,
                documentTitle(documentId),
                stage == null ? null : stage.name(),
                cuttingRequired,
                unifiedCutReady,
                unifiedCutVersionId,
                unifiedCutSourceAnnotatorId,
                unifiedCutSourceName,
                structuredReady,
                arbitrationRequired,
                decidedCount,
                undecidedCount,
                arbitrationReady,
                diagramReviewRequired,
                diagramReviewPassed,
                finalVersionReady,
                List.copyOf(blockers));
        return new DocumentReadiness(view, round);
    }

    /**
     * 任务是否就绪只看前置检查；最终版本由任务级确认负责生成，
     * 因此“最终版本尚未生成”只用于展示，不计入 ready 判断。
     */
    private static List<String> prerequisiteBlockers(DocumentReadinessView view) {
        return view.blockers().stream()
                .filter(blocker -> !FINAL_VERSION_BLOCKER.equals(blocker))
                .toList();
    }

    @Override
    public ConflictStats documentStats(AnnotationTask task, String documentId) {
        if (task == null || isBlank(documentId)) {
            return ConflictStats.empty();
        }
        TaskRound round = currentRound(task, documentId, null);
        if (round == null) {
            return ConflictStats.empty();
        }
        try {
            Set<String> conflicts = currentConflictIds(round, documentId);
            Map<String, AdjudicationRecord> decisions = decisionsOf(round.roundId());
            Set<String> pendingExperts = pendingExpertConflictIds(task, round);
            int decided = 0;
            int expertPending = 0;
            for (String conflictId : conflicts) {
                if (effectiveDecision(decisions.get(conflictId))) {
                    decided++;
                }
                if (pendingExperts.contains(conflictId)) {
                    expertPending++;
                }
            }
            return new ConflictStats(conflicts.size(), decided, conflicts.size() - decided,
                    expertPending);
        } catch (RuntimeException failure) {
            return ConflictStats.empty();
        }
    }

    private ArbitrationCheck arbitrationCheck(
            AnnotationTask task, List<Submission> submissions, TaskRound round) {
        if (round == null) {
            return new ArbitrationCheck(0, 0, 0, false);
        }
        Set<String> conflicts;
        try {
            conflicts = currentConflictIds(round, round.documentId());
        } catch (RuntimeException failure) {
            // 无法计算当前冲突集合时宁可阻塞，也不要放行未裁定冲突。
            return new ArbitrationCheck(0, 1, 0, false);
        }
        Map<String, AdjudicationRecord> decisions = decisionsOf(round.roundId());
        Set<String> pendingExperts = pendingExpertConflictIds(task, round);
        int decided = 0;
        int undecided = 0;
        int expertPending = 0;
        for (String conflictId : conflicts) {
            AdjudicationRecord decision = decisions.get(conflictId);
            // 专家问题未回复时，即使已有普通裁定，也不能视为可确认；先回复专家或撤回问题。
            if (pendingExperts.contains(conflictId)) {
                expertPending++;
            }
            if (effectiveDecision(decision)) {
                decided++;
                continue;
            }
            undecided++;
        }
        return new ArbitrationCheck(decided, undecided, expertPending,
                undecided == 0 && expertPending == 0);
    }

    /** 本任务当前轮次中仍处于 PENDING 的专家问题所对应的冲突编号。 */
    private Set<String> pendingExpertConflictIds(AnnotationTask task, TaskRound round) {
        if (task == null || isBlank(task.taskId()) || round == null) {
            return Set.of();
        }
        List<ExpertQuestion> questions;
        try {
            questions = adjudicationRepository.findExpertQuestionsByTask(
                    task.taskId(), QuestionStatus.PENDING);
        } catch (RuntimeException failure) {
            return Set.of();
        }
        Set<String> conflicts = new LinkedHashSet<>();
        for (ExpertQuestion question : questions) {
            if (question == null || isBlank(question.conflictId())) {
                continue;
            }
            // 不同轮次/不同文书的冲突编号会重复；只认当前轮次，历史 round_id 为空的问题不再参与门禁。
            if (!round.roundId().equals(question.roundId())) {
                continue;
            }
            conflicts.add(question.conflictId());
        }
        return conflicts;
    }

    /** 旧记录通过“提交专家”挂起：方法为“提交专家”或结果为“专家裁定”占位。 */
    private static boolean expertSuspended(AdjudicationRecord decision) {
        if (decision == null || isBlank(decision.result())) {
            return false;
        }
        String method = decision.method() == null ? "" : decision.method();
        String result = decision.result();
        return method.contains("提交专家") || method.contains("专家裁定") || result.contains("专家裁定");
    }

    /** 切分轮任意一对标注员一致度超过 80% 时免逐条裁定冲突。 */
    private boolean cuttingHighAgreement(TaskRound round, String documentId) {
        if (round == null || round.type() != RoundType.CUTTING) {
            return false;
        }
        List<Submission> submissions = validSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null));
        List<PairAgreement> pairs = pairAgreements(submissions, documentId);
        return !pairs.isEmpty()
                && pairs.stream().allMatch(pair -> pair.agreement() > 80.0);
    }

    private static DiagramReview latestReview(List<DiagramReview> reviews) {
        if (reviews == null) {
            return null;
        }
        return reviews.stream()
                .filter(Objects::nonNull)
                .max(Comparator
                        .comparing((DiagramReview review) -> review.reviewedAt() == null
                                ? LocalDateTime.MIN : review.reviewedAt())
                        .thenComparing(review -> review.reviewId() == null ? "" : review.reviewId()))
                .orElse(null);
    }

    private int conflictCount(List<Submission> submissions, TaskRound round) {
        if (round == null || submissions == null || submissions.size() < 2) {
            return 0;
        }
        try {
            List<DiffItem> diffs = adjudicationRule.classify(
                    submissions.get(0).content(), submissions.get(1).content(), round.type());
            return diffs == null ? 0 : diffs.size();
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private boolean finalVersionExists(String taskId, String documentId, String roundId) {
        if (!isBlank(roundId)
                && adjudicationRepository.findFinalVersionByRound(roundId, VersionType.FINAL).isPresent()) {
            return true;
        }
        if (adjudicationRepository.findFinalVersion(taskId, documentId, VersionType.FINAL).isPresent()) {
            return true;
        }
        return adjudicationRepository.findFinalVersion(taskId, documentId).isPresent();
    }

    /** 统计裁定“选择某位标注员结果”的票数，返回得票最多的标注员。 */
    private String decisionWinner(AnnotationTask task, TaskRound round) {
        if (task == null || round == null) {
            return null;
        }
        Map<String, Integer> votes = new LinkedHashMap<>();
        Map<String, String> annotatorNames = accountNames(taskAnnotatorIds(task));
        for (AdjudicationRecord decision : decisionsOf(round.roundId()).values()) {
            if (!effectiveDecision(decision) || isBlank(decision.method())) {
                continue;
            }
            String method = decision.method();
            for (String annotatorId : taskAnnotatorIds(task)) {
                String name = annotatorNames.getOrDefault(annotatorId, annotatorId);
                if (!isBlank(name) && method.contains(name)) {
                    votes.merge(annotatorId, 1, Integer::sum);
                }
            }
        }
        return votes.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    /**
     * 最终版本生成：统一切分只提供骨架，要素按裁定逐段合并，关系/图示按裁定选中的
     * 标注员整体采用。旧实现只做“整份复制某位标注员”，保留为无法解析历史数据时的兜底。
     */
    private void saveFinalVersion(
            AnnotationTask task, String documentId, TaskRound round, CutVersion unifiedCut,
            String confirmerId, LocalDateTime now, List<Map<String, Object>> diagramOverride) {
        if (round != null && unifiedCut != null) {
            // 专家提交过图示时，最终版本采用专家图示；否则由仲裁员当前裁定结果生成并保存。
            Diagram authoritative = annotationRepository.findAuthoritativeDiagram(round.roundId())
                    .orElse(null);
            boolean hasOverride = diagramOverride != null && !diagramOverride.isEmpty();
            if (!hasOverride && authoritative != null
                    && "EXPERT".equalsIgnoreCase(authoritative.authorRole())
                    && authoritative.relationVersionId() != null) {
                String elementVersionId = annotationRepository
                        .findElementVersionByRelationVersion(authoritative.relationVersionId())
                        .orElse(null);
                if (elementVersionId != null) {
                    adjudicationRepository.saveFinalVersion(new FinalVersion(
                            null, task.taskId(), documentId, round.roundId(), VersionType.FINAL,
                            unifiedCut.versionId(), elementVersionId,
                            authoritative.relationVersionId(), authoritative.diagramId(),
                            task.guideVersion(), confirmerId, now, "CONFIRMED"));
                    return;
                }
            }
            List<Submission> submissions = validSubmissions(
                    annotationRepository.findSubmissionsByRound(round.roundId(), null));
            FinalAnnotationComposer.Result composed = finalAnnotationComposer.compose(
                    unifiedCut, documentText(documentId), submissions,
                    new ArrayList<>(decisionsOf(round.roundId()).values()));
            if (composed != null) {
                AnnotationVersionChainBuilder.Snapshot snapshot = composed.snapshot();
                String elementVersionId = annotationRepository.saveElements(
                        unifiedCut.versionId(), snapshot.elements());
                String relationVersionId = annotationRepository.saveRelations(
                        elementVersionId, snapshot.relations());
                AnnotationVersionChainBuilder.DiagramTemplate template = snapshot.diagram();
                if (hasOverride) {
                    template = AnnotationVersionChainBuilder.diagramOf(
                            new AnnotationContent(List.of(), List.of(), List.of(), diagramOverride),
                            payloadAdapter);
                }
                String diagramId = template == null ? null
                        : annotationRepository.saveDiagram(new Diagram(
                                null, relationVersionId, template.nodes(),
                                template.edges(), template.layout(), 1,
                                null, confirmerId, now, round.roundId(), "ARBITER", true));
                adjudicationRepository.saveFinalVersion(new FinalVersion(
                        null, task.taskId(), documentId, round.roundId(), VersionType.FINAL,
                        unifiedCut.versionId(), elementVersionId, relationVersionId, diagramId,
                        task.guideVersion(), confirmerId, now, "CONFIRMED"));
                return;
            }
        }
        saveFinalVersionLegacy(task, documentId, round, unifiedCut, confirmerId, now);
    }

    private void saveFinalVersionLegacy(
            AnnotationTask task, String documentId, TaskRound round, CutVersion unifiedCut,
            String confirmerId, LocalDateTime now) {
        String cutVersionId = unifiedCut == null ? null : unifiedCut.versionId();
        String elementVersionId = cutVersionId == null ? null
                : annotationRepository.findLatestElementVersion(cutVersionId).orElse(null);
        String relationVersionId = elementVersionId == null ? null
                : annotationRepository.findLatestRelationVersion(elementVersionId).orElse(null);
        String diagramId = relationVersionId == null ? null
                : annotationRepository.findDiagramByRelationVersion(relationVersionId)
                        .map(Diagram::diagramId).orElse(null);
        if (diagramId == null && round != null) {
            // 统一切分只复制切分点，没有自己的要素/关系链；最终版本仍应引用
            // 当前轮次已持久化的图示，避免审查结果与最终产物脱节。
            Diagram diagram = annotationRepository.findDiagramByRound(round.roundId(), null)
                    .orElse(null);
            if (diagram != null) {
                diagramId = diagram.diagramId();
                relationVersionId = diagram.relationVersionId();
                elementVersionId = relationVersionId == null ? null
                        : annotationRepository.findElementVersionByRelationVersion(relationVersionId)
                                .orElse(elementVersionId);
            }
        }
        if (round != null && unifiedCut != null) {
            // 裁定结果按“选择某位标注员结果”记录在 method 中：先选中的那一位的
            // 要素/关系/图示，再把它重建到统一切分版本下，保证最终版本是一条完整版本链。
            String winnerId = decisionWinner(task, round);
            if (winnerId != null) {
                CutVersion winnerCut = annotationRepository
                        .findCutVersionByRound(round.roundId(), winnerId).orElse(null);
                if (winnerCut != null) {
                    String sourceElement = annotationRepository
                            .findLatestElementVersion(winnerCut.versionId()).orElse(null);
                    if (sourceElement != null) {
                        elementVersionId = sourceElement;
                        relationVersionId = annotationRepository
                                .findLatestRelationVersion(sourceElement).orElse(null);
                        diagramId = relationVersionId == null ? null
                                : annotationRepository.findDiagramByRelationVersion(relationVersionId)
                                        .map(Diagram::diagramId).orElse(null);
                    }
                }
            }
            if (elementVersionId != null
                    && annotationRepository.findLatestElementVersion(unifiedCut.versionId()).isEmpty()) {
                String sourceElement = elementVersionId;
                String sourceRelation = relationVersionId != null ? relationVersionId
                        : annotationRepository.findLatestRelationVersion(sourceElement).orElse(null);
                Diagram sourceDiagram = diagramId == null ? null
                        : annotationRepository.findDiagram(diagramId).orElse(null);
                String rebuiltElement = annotationRepository.saveElements(
                        unifiedCut.versionId(),
                        annotationRepository.findElementsByVersion(sourceElement));
                List<Relation> sourceRelations = sourceRelation == null ? List.of()
                        : annotationRepository.findRelationsByVersion(sourceRelation);
                String rebuiltRelation = annotationRepository.saveRelations(
                        rebuiltElement, sourceRelations);
                if (sourceDiagram != null) {
                    diagramId = annotationRepository.saveDiagram(new Diagram(
                            null, rebuiltRelation, sourceDiagram.nodes(),
                            sourceDiagram.edges(), sourceDiagram.layout(), 1, null,
                            confirmerId, now));
                }
                elementVersionId = rebuiltElement;
                relationVersionId = rebuiltRelation;
            }
        }
        FinalVersion version = new FinalVersion(
                null,
                task.taskId(),
                documentId,
                round.roundId(),
                VersionType.FINAL,
                cutVersionId,
                elementVersionId,
                relationVersionId,
                diagramId,
                task.guideVersion(),
                confirmerId,
                now,
                "CONFIRMED");
        adjudicationRepository.saveFinalVersion(version);
    }

    private static TaskWorkflow workflowOf(AnnotationTask task) {
        TaskWorkflow workflow = task == null ? null : task.workflow();
        if (workflow != null) {
            return workflow;
        }
        // 历史任务没有 workflow 配置时按“所有环节都需要”处理，保持原先最终确认口径。
        return TaskWorkflow.full();
    }

    private static List<String> taskDocumentIds(AnnotationTask task) {
        if (task == null || isBlank(task.documentId())) {
            return List.of();
        }
        return List.of(task.documentId());
    }

    private static List<Submission> validSubmissions(List<Submission> submissions) {
        if (submissions == null) {
            return List.of();
        }
        return submissions.stream()
                .filter(submission -> submission != null
                        && (submission.status() == null
                        || submission.status() == SubmissionStatus.SUBMITTED
                        || submission.status() == SubmissionStatus.LOCKED))
                .toList();
    }

    private static List<String> copyList(List<String> values) {
        return values == null ? List.of() : List.copyOf(values);
    }

    private String documentTitle(String documentId) {
        if (documentRepository == null || isBlank(documentId)) {
            return documentId;
        }
        return documentRepository.findById(documentId)
                .map(Document::title)
                .filter(title -> !isBlank(title))
                .orElse(documentId);
    }

    private static boolean reviewPassed(DiagramReview review) {
        if (review == null || isBlank(review.result())) {
            return false;
        }
        if (review.errors() != null && !review.errors().isEmpty()) {
            return false;
        }
        String result = review.result().trim().toUpperCase(Locale.ROOT);
        if (result.contains("不通过") || result.contains("未通过")) {
            return false;
        }
        return result.contains("通过")
                || result.equals("PASS")
                || result.equals("PASSED")
                || result.equals("APPROVED");
    }

    private AuthAttempt authenticate(String credential, IdentityType required, String forbidden) {
        LoginUser user = sessionRepository.findByCredential(credential).orElse(null);
        if (user == null) {
            return new AuthAttempt(null, "登录已失效，请重新登录");
        }
        Account account = accountRepository.findById(user.accountId()).orElse(null);
        if (account == null) {
            return new AuthAttempt(null, "账号不存在");
        }
        if (!identityRule.isEnabled(account)) {
            return new AuthAttempt(null, "账号已停用，请联系管理员");
        }
        if (required != null
                && (user.identity() != required || !identityRule.hasRole(account, required))) {
            return new AuthAttempt(null, forbidden);
        }
        return new AuthAttempt(new Actor(user, account), null);
    }

    private TaskAccess arbiterTask(String taskId, String accountId) {
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return new TaskAccess(null, "任务不存在");
        }
        if (accountId == null || !accountId.equals(task.arbiterId())) {
            return new TaskAccess(null, ARBITER_FORBIDDEN);
        }
        if (task.status() == TaskStatus.WITHDRAWN) {
            return new TaskAccess(null, "任务已撤回，不能继续裁定");
        }
        return new TaskAccess(task, null);
    }

    /** 图示审查、最终确认及最终确认阶段退回只允许任务的有效最终审查人操作。 */
    private TaskAccess finalReviewerTask(String taskId, String accountId) {
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return new TaskAccess(null, "任务不存在");
        }
        String reviewerId = task.effectiveFinalReviewerId();
        if (accountId == null || reviewerId == null || !accountId.equals(reviewerId)) {
            return new TaskAccess(null, FINAL_REVIEWER_FORBIDDEN);
        }
        if (task.status() == TaskStatus.WITHDRAWN) {
            return new TaskAccess(null, "任务已撤回，不能继续裁定");
        }
        return new TaskAccess(task, null);
    }

    /** 本轮全部非空去重标注员均存在 active 提交（SUBMITTED/LOCKED）。 */
    private boolean allAnnotatorsSubmitted(AnnotationTask task, TaskRound round) {
        if (task == null || round == null || round.closedAt() != null) {
            return false;
        }
        List<String> annotatorIds = taskAnnotatorIds(task);
        if (annotatorIds.isEmpty()) {
            return false;
        }
        List<Submission> submissions = annotationRepository.findSubmissionsByRound(
                round.roundId(), null);
        if (submissions == null) {
            return false;
        }
        Set<String> activeAnnotators = new HashSet<>();
        for (Submission submission : submissions) {
            if (submission != null && RoundPolicy.active(submission)
                    && submission.annotatorId() != null) {
                activeAnnotators.add(submission.annotatorId());
            }
        }
        return activeAnnotators.containsAll(annotatorIds);
    }

    /**
     * 解析当前轮次：优先返回请求类型对应的 open 轮；若该阶段刚被推进而轮次已关闭，
     * 回退到任务状态推导出的当前轮，避免裁定后刷新出现“当前轮次不存在”。
     */
    private TaskRound currentRound(AnnotationTask task, String documentId, RoundType requested) {
        if (task == null || isBlank(task.taskId()) || isBlank(documentId)) {
            return null;
        }
        if (requested != null) {
            Optional<TaskRound> open = roundPolicy.openRound(
                    taskRepository, task.taskId(), documentId, requested);
            if (open.isPresent()) {
                return open.get();
            }
            // 指定轮次没有 open 轮时，返回该类型最近一轮（已提交/已关闭），
            // 以便提交切分轮后仍停留在切分轮结果页并只读查看。
            return taskRepository.findRounds(task.taskId(), documentId).stream()
                    .filter(candidate -> candidate.type() == requested)
                    .max(Comparator
                            .comparingInt((TaskRound candidate) -> candidate.sequence())
                            .thenComparing(candidate -> candidate.openedAt() == null
                                    ? LocalDateTime.MIN : candidate.openedAt()))
                    .orElse(null);
        }
        return roundPolicy.currentRound(taskRepository, task, documentId).orElse(null);
    }

    private boolean roundFrozen(AnnotationTask task, TaskRound round) {
        if (task == null || round == null) {
            return false;
        }
        if (task.status() == TaskStatus.CONFIRMED) {
            return true;
        }
        if (taskRepository.isRoundSubmitted(round.roundId())) {
            return true;
        }
        if (round.type() == RoundType.CUTTING) {
            return round.closedAt() != null
                    || (task.status() != TaskStatus.CUTTING_PENDING && task.status() != TaskStatus.REOPENED);
        }
        return false;
    }

    /**
     * 只接受当前轮次内的持久化图示：前端传临时 id（例如 dg1）时，
     * 按当前轮 + 文书解析到已保存图示；调用方已校验真实 diagramId 的归属。
     */
    private Diagram resolveDiagramByRound(TaskRound round) {
        if (round == null) {
            return null;
        }
        Diagram byRound = annotationRepository.findDiagramByRound(round.roundId(), null).orElse(null);
        if (byRound != null) {
            return byRound;
        }
        // 兼容历史数据：没有按提交落图示时，仍从统一切分的版本链回退查找。
        CutVersion cut = annotationRepository.findCutVersionByRound(round.roundId(), null).orElse(null);
        if (cut == null) {
            return null;
        }
        String elementVersion = annotationRepository.findLatestElementVersion(cut.versionId()).orElse(null);
        if (elementVersion == null) {
            return null;
        }
        String relationVersion = annotationRepository.findLatestRelationVersion(elementVersion).orElse(null);
        if (relationVersion == null) {
            return null;
        }
        return annotationRepository.findDiagramByRelationVersion(relationVersion).orElse(null);
    }

    private Submission findByAnnotator(List<Submission> submissions, String annotatorId) {
        if (submissions == null) {
            return null;
        }
        return submissions.stream()
                .filter(item -> item.annotatorId().equals(annotatorId))
                .findFirst()
                .orElse(null);
    }

    private static List<Submission> selectSubmissions(List<Submission> all, List<String> annotatorIds) {
        List<Submission> submissions = all == null ? List.of() : all;
        if (annotatorIds == null || annotatorIds.isEmpty()) {
            return submissions;
        }
        Map<String, Submission> byAnnotator = new LinkedHashMap<>();
        for (Submission submission : submissions) {
            byAnnotator.putIfAbsent(submission.annotatorId(), submission);
        }
        List<Submission> selected = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String annotatorId : annotatorIds) {
            if (isBlank(annotatorId) || !seen.add(annotatorId)) {
                continue;
            }
            Submission submission = byAnnotator.get(annotatorId);
            if (submission != null) {
                selected.add(submission);
            }
        }
        return selected;
    }

    private static String detailOf(
            List<IntervalAnnotation> annotations, String annotatorId, IntervalBlock block) {
        if (annotations == null || isBlank(annotatorId) || block == null) {
            return "";
        }
        for (IntervalAnnotation annotation : annotations) {
            if (!annotatorId.equals(annotation.annotatorId()) || annotation.elements() == null) {
                continue;
            }
            IntervalElement best = null;
            for (IntervalElement element : annotation.elements()) {
                if (element == null || element.start() == null || element.end() == null) {
                    continue;
                }
                if (element.start() <= block.start() && element.end() >= block.end()) {
                    if (best == null
                            || (element.end() - element.start()) < (best.end() - best.start())) {
                        best = element;
                    }
                }
            }
            if (best != null && best.text() != null && !best.text().isBlank()) {
                return best.text();
            }
        }
        return block.text() == null ? "" : block.text();
    }

    private List<IntervalConflict> relationConflicts(
            List<ParsedSubmission> parsedSubmissions,
            String documentText,
            Map<String, AdjudicationRecord> decisions,
            Set<String> keys,
            Map<String, ExpertQuestion> questions) {
        Map<String, List<RelationOccurrence>> groups = new LinkedHashMap<>();
        for (ParsedSubmission parsed : parsedSubmissions) {
            for (RelationOccurrence occurrence : relationsOf(parsed, documentText)) {
                groups.computeIfAbsent(occurrence.relationKey(), key -> new ArrayList<>())
                        .add(occurrence);
            }
        }
        if (groups.isEmpty()) {
            return List.of();
        }
        List<IntervalConflict> rows = new ArrayList<>();
        for (Map.Entry<String, List<RelationOccurrence>> group : groups.entrySet()) {
            List<RelationOccurrence> occurrences = group.getValue();
            Map<String, List<RelationOccurrence>> byAnnotator = new LinkedHashMap<>();
            Set<String> signatures = new LinkedHashSet<>();
            for (RelationOccurrence occurrence : occurrences) {
                byAnnotator.computeIfAbsent(occurrence.annotatorId(), key -> new ArrayList<>())
                        .add(occurrence);
                signatures.add(occurrence.signature());
            }
            boolean allPresent = parsedSubmissions.stream()
                    .allMatch(parsed -> byAnnotator.containsKey(parsed.annotation().annotatorId()));
            boolean identical = allPresent && signatures.size() == 1
                    && byAnnotator.values().stream().allMatch(list -> list.size() == 1);
            if (identical) {
                continue;
            }
            int start = occurrences.stream().mapToInt(RelationOccurrence::start).min().orElse(0);
            int end = occurrences.stream().mapToInt(RelationOccurrence::end).max().orElse(0);
            start = Math.max(0, Math.min(start, documentText.length()));
            end = Math.max(start, Math.min(end, documentText.length()));
            if (end <= start) {
                continue;
            }
            List<String> sortedSignatures = new ArrayList<>(signatures);
            sortedSignatures.sort(String::compareTo);
            String conflictId = "r-" + start + "-" + end + "-"
                    + shortHash(group.getKey() + "|" + String.join("||", sortedSignatures));
            if (!keys.add(conflictId)) {
                throw new IllegalStateException("关系区间键重复: " + conflictId);
            }
            List<IntervalValue> values = new ArrayList<>();
            for (ParsedSubmission parsed : parsedSubmissions) {
                String annotatorId = parsed.annotation().annotatorId();
                String annotatorName = parsed.annotation().annotatorName();
                List<RelationOccurrence> own = byAnnotator.getOrDefault(annotatorId, List.of());
                if (own.isEmpty()) {
                    values.add(new IntervalValue(annotatorId, annotatorName, "关系",
                            "", "", false, null, null));
                    continue;
                }
                int elementStart = own.stream().mapToInt(RelationOccurrence::start).min().orElse(start);
                int elementEnd = own.stream().mapToInt(RelationOccurrence::end).max().orElse(end);
                values.add(new IntervalValue(
                        annotatorId,
                        annotatorName,
                        "关系",
                        distinctJoin(own.stream().map(RelationOccurrence::value).toList()),
                        distinctJoin(own.stream().map(RelationOccurrence::detail).toList()),
                        true,
                        elementStart,
                        elementEnd));
            }
            String text = documentText.substring(start, end);
            rows.add(toConflict(conflictId, start, end, text, "关系", values, decisions, questions));
        }
        return rows;
    }

    private static List<RelationOccurrence> relationsOf(
            ParsedSubmission parsed, String documentText) {
        AnnotationContent content = parsed.content();
        if (content == null || content.relations() == null || content.relations().isEmpty()) {
            return List.of();
        }
        List<RelationOccurrence> occurrences = new ArrayList<>();
        for (Map<String, Object> relation : content.relations()) {
            if (relation == null) {
                continue;
            }
            List<String> memberIds = memberIds(relation);
            if (memberIds.isEmpty()) {
                continue;
            }
            List<MemberRange> ranges = new ArrayList<>();
            boolean resolved = true;
            for (String memberId : memberIds) {
                IntervalElement element = parsed.elementsById().get(memberId);
                if (element == null || element.start() == null || element.end() == null) {
                    resolved = false;
                    break;
                }
                ranges.add(new MemberRange(element.start(), element.end()));
            }
            if (!resolved || ranges.isEmpty()) {
                continue;
            }
            ranges.sort(Comparator.comparingInt(MemberRange::start)
                    .thenComparingInt(MemberRange::end));
            int start = ranges.stream().mapToInt(MemberRange::start).min().orElse(0);
            int end = ranges.stream().mapToInt(MemberRange::end).max().orElse(0);
            if (end <= start) {
                continue;
            }
            String type = stringOf(relation.get("type")).trim();
            List<String> rangeTexts = ranges.stream()
                    .map(range -> range.start() + ":" + range.end())
                    .toList();
            String signature = (type.isEmpty() ? "" : type) + "|" + String.join("|", rangeTexts);
            String formal = stringOf(relation.get("formal")).trim();
            String value = !formal.isEmpty()
                    ? formal
                    : (type.isEmpty() ? "关系" : type) + "(" + String.join(", ", rangeTexts) + ")";
            String span = start >= 0 && end <= documentText.length()
                    ? documentText.substring(start, end) : "";
            String detail = formal.isEmpty() ? span
                    : formal + (span.isEmpty() ? "" : "：" + span);
            String relationId = stringOf(relation.get("id")).trim();
            String relationKey = !relationId.isEmpty()
                    ? "id:" + relationId : "sig:" + signature;
            occurrences.add(new RelationOccurrence(
                    parsed.annotation().annotatorId(),
                    parsed.annotation().annotatorName(),
                    relationKey, signature, value, detail, start, end));
        }
        return occurrences;
    }

    private static List<String> memberIds(Map<String, Object> relation) {
        List<String> ids = new ArrayList<>();
        Object members = relation.get("members");
        if (members instanceof List<?> list) {
            for (Object member : list) {
                String id = stringOf(member).trim();
                if (!id.isEmpty()) {
                    ids.add(id);
                }
            }
        }
        if (ids.isEmpty()) {
            String from = stringOf(relation.get("from")).trim();
            String to = stringOf(relation.get("to")).trim();
            if (!from.isEmpty()) {
                ids.add(from);
            }
            if (!to.isEmpty()) {
                ids.add(to);
            }
        }
        return ids;
    }

    private IntervalConflict toConflict(
            String conflictId,
            int start,
            int end,
            String text,
            String differenceType,
            List<IntervalValue> values,
            Map<String, AdjudicationRecord> decisions,
            Map<String, ExpertQuestion> questions) {
        AdjudicationRecord decision = decisions.get(conflictId);
        ExpertQuestion question = questions == null ? null : questions.get(conflictId);
        return new IntervalConflict(
                conflictId,
                start,
                end,
                text,
                differenceType,
                List.copyOf(values),
                decision != null,
                decision == null ? null : selectedAnnotatorId(decision, values),
                decision == null ? null : firstNonBlank(decision.result(), decision.valueA()),
                decision == null ? null : decision.method(),
                decision == null ? null : decision.reason(),
                ExpertQuestionReadModel.expertStatus(question).name(),
                question == null ? null : question.questionId(),
                decision == null ? null : decision.decidedAt(),
                decision == null || isBlank(decision.arbiterId())
                        ? null : accountName(decision.arbiterId()));
    }

    private static String distinctJoin(List<String> values) {
        Set<String> distinct = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                distinct.add(value.trim());
            }
        }
        return String.join("；", distinct);
    }

    private static String shortHash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                builder.append(String.format("%02x", digest[i]));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ignored) {
            return Integer.toHexString(value.hashCode());
        }
    }

    private String selectedAnnotatorId(AdjudicationRecord decision, List<IntervalValue> values) {
        if (decision == null) {
            return null;
        }
        String chosenName = chosenName(decision.method());
        String result = firstNonBlank(decision.result(), decision.valueA());
        // 优先从 valueB 的结构化载荷里直接取 selectedAnnotatorId，避免仅靠姓名/值反查。
        String fromPayload = selectedAnnotatorIdFromPayload(decision.valueB(), result);
        if (!isBlank(fromPayload)) {
            return fromPayload;
        }
        if (!isBlank(chosenName) && values != null) {
            for (IntervalValue value : values) {
                if (chosenName.equals(value.annotatorName())) {
                    return value.annotatorId();
                }
            }
        }
        if (!isBlank(result) && values != null) {
            for (IntervalValue value : values) {
                if (result.equals(value.value())) {
                    return value.annotatorId();
                }
            }
        }
        return null;
    }

    private String selectedAnnotatorIdFromPayload(String valueB, String result) {
        if (isBlank(valueB)) {
            return null;
        }
        String text = valueB.trim();
        try {
            if (text.startsWith("{")) {
                Map<String, Object> payload = payloadAdapter.mapFromJson(text);
                String direct = stringOf(payload.get("selectedAnnotatorId"));
                if (!isBlank(direct)) {
                    return direct;
                }
                String selectedValue = stringOf(payload.get("selectedValue"));
                Object nested = payload.get("values");
                if (nested instanceof List<?> list) {
                    String byValue = annotatorIdInValues(list, selectedValue, result);
                    if (!isBlank(byValue)) {
                        return byValue;
                    }
                }
                // 旧格式：{annotatorId: value}，用裁定结果匹配唯一的 key。
                if (!isBlank(result)) {
                    for (Map.Entry<String, Object> entry : payload.entrySet()) {
                        if (result.equals(stringOf(entry.getValue()))) {
                            return entry.getKey();
                        }
                    }
                }
                return null;
            }
            if (text.startsWith("[")) {
                List<Map<String, Object>> items = payloadAdapter.listFromJson(text);
                for (Map<String, Object> item : items) {
                    if (Boolean.TRUE.equals(item.get("selected"))) {
                        String id = stringOf(item.get("annotatorId"));
                        if (!isBlank(id)) {
                            return id;
                        }
                    }
                }
                return annotatorIdInValues(items, "", result);
            }
        } catch (RuntimeException ignored) {
            // 旧裁定记录可能不是 JSON，继续回退到 method/result 匹配。
        }
        return null;
    }

    private static String annotatorIdInValues(
            List<?> items, String selectedValue, String result) {
        if (items == null) {
            return null;
        }
        String fallback = null;
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String id = stringOf(map.get("annotatorId"));
            String value = stringOf(map.get("value"));
            String type = stringOf(map.get("type"));
            if (!isBlank(selectedValue)
                    && (selectedValue.equals(value) || selectedValue.equals(type))) {
                return id;
            }
            if (!isBlank(result)
                    && (result.equals(value) || result.equals(type))
                    && isBlank(fallback)) {
                fallback = id;
            }
        }
        return fallback;
    }

    private static String chosenName(String method) {
        if (isBlank(method)) {
            return "";
        }
        String value = method.trim();
        if (value.startsWith("选择")) {
            value = value.substring(2).trim();
        }
        return value;
    }

    /**
     * 任务数据的统一读取权限：任务管理者（发布者）、仲裁员、标注员、管理员，
     * 以及被该任务问过问题的专家。最终版本、合成图示、提交图示、图示审查共用这一套。
     */
    private boolean canReadTaskData(AnnotationTask task, LoginUser user) {
        if (task == null || user == null || user.identity() == null) {
            return false;
        }
        if (user.identity() == IdentityType.ADMIN) {
            return true;
        }
        String accountId = user.accountId();
        if (accountId == null) {
            return false;
        }
        if (accountId.equals(task.publisherId()) || accountId.equals(task.arbiterId())
                || accountId.equals(task.effectiveFinalReviewerId())) {
            return true;
        }
        if (task.annotatorIds() != null && task.annotatorIds().contains(accountId)) {
            return true;
        }
        if (user.identity() == IdentityType.EXPERT) {
            try {
                return adjudicationRepository.findExpertQuestionsByTask(task.taskId(), null).stream()
                        .anyMatch(question -> question != null
                                && accountId.equals(question.expertId()));
            } catch (RuntimeException failure) {
                return false;
            }
        }
        return false;
    }

    private static QuestionStatus replyStatus(ExpertReplyCommand command) {
        // 专家回复统一收敛为一次提交：只产生“已回复”，不再有需要补充信息/无法判断分支。
        return QuestionStatus.REPLIED;
    }

    private static String replyContent(ExpertReplyCommand command) {
        List<String> parts = new ArrayList<>();
        if (command.conclusion() != null && !command.conclusion().isBlank()) {
            parts.add(command.conclusion());
        }
        if (command.reason() != null && !command.reason().isBlank()) {
            parts.add(command.reason());
        }
        return String.join("\n", parts);
    }

    private CutVersion cutFromSubmission(Submission submission, RoundType type) {
        if (submission == null || isBlank(submission.content()) || payloadAdapter == null) {
            return null;
        }
        try {
            AnnotationContent content = payloadAdapter.fromStorageJson(submission.content());
            List<Map<String, Object>> rows = content.segments().isEmpty()
                    ? content.pieces() : content.segments();
            if (rows.isEmpty()) {
                return null;
            }
            List<String> points = new ArrayList<>();
            List<String> paragraphIds = new ArrayList<>();
            int offset = 0;
            for (int i = 0; i < rows.size(); i++) {
                Map<String, Object> row = rows.get(i);
                if (row == null) {
                    continue;
                }
                Integer start = intOf(row.get("start"));
                Integer end = intOf(row.get("end"));
                String text = stringOf(row.get("text"));
                if (start != null && end != null && end > start) {
                    offset = end;
                } else {
                    offset += text.length();
                }
                String id = stringOf(row.get("id"));
                paragraphIds.add(id.isBlank() ? "P" + (i + 1) : id);
                if (i + 1 < rows.size()) {
                    points.add(String.valueOf(offset));
                }
            }
            if (points.isEmpty()) {
                return null;
            }
            return new CutVersion(null, submission.taskId(), submission.documentId(), null,
                    type, submission.roundId(), points, paragraphIds, LocalDateTime.now());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private Map<String, String> accountNames(java.util.Collection<String> accountIds) {
        if (accountIds == null || accountIds.isEmpty() || accountRepository == null) {
            return Map.of();
        }
        Map<String, String> names = new HashMap<>();
        for (var entry : accountRepository.findByIds(accountIds).entrySet()) {
            String name = entry.getValue() == null ? null : entry.getValue().name();
            if (!isBlank(name)) {
                names.put(entry.getKey(), name);
            }
        }
        return names;
    }

    private String accountName(String accountId) {
        if (isBlank(accountId) || accountRepository == null) {
            return isBlank(accountId) ? "" : accountId;
        }
        return accountRepository.findById(accountId)
                .map(Account::name)
                .filter(name -> !isBlank(name))
                .orElse(accountId);
    }

    private List<SegmentView> segments(Submission submission) {
        if (submission == null || isBlank(submission.content()) || payloadAdapter == null) {
            return List.of();
        }
        try {
            String fallback = documentText(submission.documentId());
            AnnotationContent content = payloadAdapter.fromStorageJson(submission.content());
            Map<String, SegmentView> values = new LinkedHashMap<>();
            addSegmentRows(values, content.pieces(), fallback);
            addSegmentRows(values, content.segments(), fallback);
            return List.copyOf(values.values());
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private static void addSegmentRows(
            Map<String, SegmentView> target, List<Map<String, Object>> rows, String fallback) {
        if (rows == null) {
            return;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            String id = stringOf(row.get("id"));
            Integer start = intOf(row.get("start"));
            Integer end = intOf(row.get("end"));
            String text = stringOf(row.get("text"));
            if (text.isBlank()) {
                text = slice(fallback, start, end);
            }
            if (id.isBlank() && text.isBlank()) {
                continue;
            }
            String type = stringOf(row.get("type"));
            SegmentView existing = target.get(id);
            if (existing == null
                    || (existing.text() == null || existing.text().isBlank()) && !text.isBlank()) {
                target.put(id, new SegmentView(id, text, type, start, end));
            }
        }
    }

    private static String slice(String text, Integer start, Integer end) {
        if (text == null || start == null || end == null || start < 0 || end <= start || end > text.length()) {
            return "";
        }
        return text.substring(start, end);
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

    private static Integer intOf(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Map<String, String> segmentTexts(Submission submission) {
        if (submission == null || isBlank(submission.content()) || payloadAdapter == null) {
            return Map.of();
        }
        try {
            String fallback = documentText(submission.documentId());
            AnnotationContent content = payloadAdapter.fromStorageJson(submission.content());
            Map<String, String> texts = new LinkedHashMap<>();
            indexTexts(content.segments(), texts, fallback);
            indexTexts(content.pieces(), texts, fallback);
            return texts;
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private static void indexTexts(
            List<Map<String, Object>> rows, Map<String, String> target, String fallback) {
        if (rows == null) {
            return;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            String id = stringOf(row.get("id"));
            String text = stringOf(row.get("text"));
            if (text.isBlank()) {
                text = slice(fallback, intOf(row.get("start")), intOf(row.get("end")));
            }
            if (!id.isBlank() && !text.isBlank()) {
                target.putIfAbsent(id, text);
            }
        }
    }

    private static String detailOf(String value, Map<String, String> texts) {
        if (isBlank(value) || texts == null || texts.isEmpty()) {
            return "";
        }
        Map<String, String> fields = new LinkedHashMap<>();
        Matcher matcher = TOKEN_FIELD.matcher(value);
        while (matcher.find()) {
            fields.put(matcher.group(1).toUpperCase(), matcher.group(2).trim());
        }
        if (fields.isEmpty()) {
            return "";
        }
        String from = fields.get("FROM");
        String to = fields.get("TO");
        if (!isBlank(from) && !isBlank(to)) {
            return from + quoteText(texts.get(from)) + " → " + to + quoteText(texts.get(to));
        }
        String id = fields.get("ID");
        if (!isBlank(id)) {
            String text = texts.get(id);
            if (isBlank(text)) {
                text = fields.get("TEXT");
            }
            return id + quoteText(text);
        }
        String text = fields.get("TEXT");
        return isBlank(text) ? "" : quoteText(text);
    }

    private static String quoteText(String text) {
        if (isBlank(text)) {
            return "";
        }
        String value = text.replaceAll("\\s+", " ").trim();
        if (value.length() > 120) {
            value = value.substring(0, 120) + "…";
        }
        return "「" + value + "」";
    }

    private static String stringOf(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private record TaskAccess(AnnotationTask task, String error) {
    }

    private record FinalSegment(
            String id,
            String text,
            String type,
            String subtype,
            boolean proposition,
            String reason,
            String difficultQuestion,
            int start,
            int end
    ) {
    }

    private record FinalRelation(
            String id,
            String type,
            List<String> members,
            String formal,
            String direction,
            int nestingLevel
    ) {
    }

    private record FinalContentEdit(
            List<FinalSegment> segments,
            List<FinalRelation> relations,
            List<Map<String, Object>> diagram,
            Set<String> segmentIds
    ) {
    }

    private record FinalContentParse(FinalContentEdit edit, String error) {
    }

    private record DocumentReadiness(DocumentReadinessView view, TaskRound round) {
    }

    private record TaskReadiness(FinalReadinessView view, List<DocumentReadiness> documents) {
    }

    private record ArbitrationCheck(
            int decidedCount, int undecidedCount, int expertPendingCount, boolean ready) {
    }

    private record ParsedSubmission(
            Submission submission,
            AnnotationContent content,
            IntervalAnnotation annotation,
            Map<String, IntervalElement> elementsById
    ) {
    }

    private record RelationOccurrence(
            String annotatorId,
            String annotatorName,
            String relationKey,
            String signature,
            String value,
            String detail,
            int start,
            int end
    ) {
    }

    private record MemberRange(int start, int end) {
    }

    private record SourceCut(String annotatorId, CutVersion version) {
    }

    private static boolean inArbitrationStage(TaskStatus status) {
        return status == TaskStatus.CUTTING_PENDING || status == TaskStatus.STRUCTURED_PENDING
                || status == TaskStatus.REOPENED || status == TaskStatus.CUTTING_CONFIRMED
                || status == TaskStatus.CONFIRMED;
    }

    private String taskName(AnnotationTask task) {
        return task == null || task.name() == null || task.name().isBlank()
                ? "未命名任务" : task.name();
    }

    private static List<String> safeIds(List<String> ids) {
        return ids == null ? List.of() : ids;
    }

    private void notifyAnnotators(AnnotationTask task, String type, String subject, String content) {
        if (task == null) {
            return;
        }
        eventPublisher.publishEvent(new DomainNotificationEvent(
                safeIds(task.annotatorIds()), type, subject, content, false));
    }

    private record Actor(LoginUser user, Account account) {
    }

    private record AuthAttempt(Actor actor, String error) {
    }
}
