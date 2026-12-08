package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.QuestionStatus;
import com.seii.legal.common.enums.RoundType;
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
import com.seii.legal.data.entity.ExpertQuestion;
import com.seii.legal.data.entity.ExpertReply;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AdjudicationRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.adjudication.CompareCommand;
import com.seii.legal.function.dto.adjudication.CompareResult;
import com.seii.legal.function.dto.adjudication.ConflictListView;
import com.seii.legal.function.dto.adjudication.ConflictQuery;
import com.seii.legal.function.dto.adjudication.ConflictView;
import com.seii.legal.function.dto.adjudication.DecideCommand;
import com.seii.legal.function.dto.adjudication.DiagramError;
import com.seii.legal.function.dto.adjudication.DiagramReviewCommand;
import com.seii.legal.function.dto.adjudication.DifferenceItemView;
import com.seii.legal.function.dto.adjudication.ExpertQuestionCommand;
import com.seii.legal.function.dto.adjudication.ExpertQuestionCreated;
import com.seii.legal.function.dto.adjudication.ExpertQuestionView;
import com.seii.legal.function.dto.adjudication.ExpertReplyCommand;
import com.seii.legal.function.dto.adjudication.FinalConfirmCommand;
import com.seii.legal.function.dto.adjudication.FinalContentView;
import com.seii.legal.function.dto.adjudication.FinalQuery;
import com.seii.legal.function.dto.adjudication.FinalVersionView;
import com.seii.legal.function.dto.adjudication.AnnotatorSummary;
import com.seii.legal.function.dto.adjudication.IntervalConflict;
import com.seii.legal.function.dto.adjudication.IntervalConflictList;
import com.seii.legal.function.dto.adjudication.IntervalConflictQuery;
import com.seii.legal.function.dto.adjudication.IntervalValue;
import com.seii.legal.function.dto.adjudication.SegmentView;
import com.seii.legal.function.support.AllowedActionResolver;
import com.seii.legal.function.support.AnnotationPayloadAdapter;
import com.seii.legal.function.support.AnnotationPayloadAdapter.AnnotationContent;
import com.seii.legal.function.support.IntervalAnnotationExtractor;
import com.seii.legal.rule.adjudication.AdjudicationRule;
import com.seii.legal.rule.annotation.DiagramRule;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalBlock;
import com.seii.legal.rule.interval.IntervalCell;
import com.seii.legal.rule.interval.IntervalElement;
import com.seii.legal.rule.interval.IntervalResult;
import com.seii.legal.rule.interval.IntervalRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdjudicationAppService {

    private static final String ARBITER_FORBIDDEN = "只有本任务仲裁员可以裁定";
    private static final String EXPERT_FORBIDDEN = "只有领域专家可以回复问题";
    private static final String CONFIRMED_READONLY = "任务已确认，当前为只读状态";
    private static final String DUPLICATE_DECISION = "该冲突已经裁定";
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
    private final IntervalRule intervalRule;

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
            IntervalRule intervalRule) {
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
        this.intervalRule = intervalRule;
    }

    @Transactional(readOnly = true)
    public AppResult<CompareResult> compare(String credential, CompareCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        TaskAccess access = arbiterTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        if (isBlank(command.annotatorA()) || isBlank(command.annotatorB())) {
            return AppResult.fail("请选择两个标注员");
        }
        if (command.annotatorA().equals(command.annotatorB())) {
            return AppResult.fail("请选择两个不同的标注员");
        }
        TaskRound round = currentRound(command.taskId(), command.documentId(), command.round());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        List<Submission> submissions = annotationRepository.findSubmissionsByRound(round.roundId(), null);
        Submission a = findByAnnotator(submissions, command.annotatorA());
        if (a == null) {
            return AppResult.fail("甲的提交不存在");
        }
        Submission b = findByAnnotator(submissions, command.annotatorB());
        if (b == null) {
            return AppResult.fail("乙的提交不存在");
        }
        Agreement agreement = adjudicationRule.difference(a.content(), b.content(), command.round());
        Map<String, String> textsA = segmentTexts(a);
        Map<String, String> textsB = segmentTexts(b);
        List<DifferenceItemView> items = new ArrayList<>();
        if (agreement.items() != null) {
            for (int i = 0; i < agreement.items().size(); i++) {
                DiffItem item = agreement.items().get(i);
                items.add(new DifferenceItemView("d" + (i + 1), item.type(), item.object(),
                        item.valueA(), item.valueB(), item.note(),
                        detailOf(item.valueA(), textsA), detailOf(item.valueB(), textsB)));
            }
        }
        CompareResult result = new CompareResult(
                round1(agreement.agreement()),
                round1(agreement.difference()),
                a.submissionId(),
                b.submissionId(),
                accountName(a.annotatorId()),
                accountName(b.annotatorId()),
                items,
                adjudicationRule.aboveEighty(agreement),
                documentText(command.documentId()),
                segments(a),
                segments(b));
        return AppResult.ok(result, List.of("进入裁定冲突", "切换标注员对"));
    }

    @Transactional(readOnly = true)
    public AppResult<ConflictListView> conflicts(String credential, ConflictQuery query) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        TaskAccess access = arbiterTask(query.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        TaskRound round = currentRound(query.taskId(), query.documentId(), query.round());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        List<AdjudicationRecord> decisions = adjudicationRepository.findDecisionsByRound(round.roundId());
        List<Submission> allSubmissions = annotationRepository.findSubmissionsByRound(round.roundId(), null);
        Submission first = isBlank(query.annotatorA())
                ? (allSubmissions.isEmpty() ? null : allSubmissions.get(0))
                : findByAnnotator(allSubmissions, query.annotatorA());
        Submission second = isBlank(query.annotatorB())
                ? (allSubmissions.size() > 1 ? allSubmissions.get(1) : null)
                : findByAnnotator(allSubmissions, query.annotatorB());
        List<Submission> submissions = first == null || second == null
                || first.annotatorId().equals(second.annotatorId())
                ? List.of()
                : List.of(first, second);
        Map<String, String> textsA = submissions.size() > 0
                ? segmentTexts(submissions.get(0)) : Map.of();
        Map<String, String> textsB = submissions.size() > 1
                ? segmentTexts(submissions.get(1)) : Map.of();
        List<ConflictView> conflicts = new ArrayList<>();
        Set<String> decidedIds = decisions.stream()
                .map(AdjudicationRecord::conflictId)
                .collect(Collectors.toSet());
        for (AdjudicationRecord decision : decisions) {
            conflicts.add(new ConflictView(decision.conflictId(), decision.differenceType(),
                    decision.differenceObject(), decision.valueA(), decision.valueB(),
                    decision.method(), decision.result(), decision.reason(), true,
                    detailOf(decision.valueA(), textsA), detailOf(decision.valueB(), textsB)));
        }
        int undecided = 0;
        if (submissions.size() >= 2) {
            List<DiffItem> diffs = adjudicationRule.classify(
                    submissions.get(0).content(), submissions.get(1).content(), query.round());
            if (diffs != null) {
                for (int i = 0; i < diffs.size(); i++) {
                    String conflictId = "d" + (i + 1);
                    if (decidedIds.contains(conflictId)) {
                        continue;
                    }
                    DiffItem item = diffs.get(i);
                    conflicts.add(new ConflictView(conflictId, item.type(), item.object(),
                            item.valueA(), item.valueB(), null, null, null, false,
                            detailOf(item.valueA(), textsA), detailOf(item.valueB(), textsB)));
                    undecided++;
                }
            }
        }
        return AppResult.ok(new ConflictListView(conflicts, conflicts.size() - undecided, undecided,
                        submissions.size() > 0 ? accountName(submissions.get(0).annotatorId())
                                : accountName(query.annotatorA()),
                        submissions.size() > 1 ? accountName(submissions.get(1).annotatorId())
                                : accountName(query.annotatorB()),
                        documentText(query.documentId()),
                        submissions.size() > 0 ? segments(submissions.get(0)) : List.of(),
                        submissions.size() > 1 ? segments(submissions.get(1)) : List.of()),
                List.of("裁定冲突", "提交领域专家"));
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
        TaskRound round = currentRound(query.taskId(), query.documentId(), query.round());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        List<Submission> submissions = selectSubmissions(
                annotationRepository.findSubmissionsByRound(round.roundId(), null),
                query.annotatorIds());
        if (submissions.isEmpty()) {
            return AppResult.fail("本轮没有可用提交");
        }
        String documentText = documentText(query.documentId());
        List<IntervalAnnotation> annotations = new ArrayList<>();
        for (Submission submission : submissions) {
            AnnotationContent content;
            try {
                content = payloadAdapter.fromStorageJson(submission.content());
            } catch (RuntimeException ignored) {
                content = payloadAdapter.empty();
            }
            annotations.add(IntervalAnnotationExtractor.extract(
                    submission.annotatorId(),
                    accountName(submission.annotatorId()),
                    content,
                    documentText));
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
                if (cell.covered() && rawType.isEmpty()) {
                    // CUTTING 轮的 type 全为空，必须给出可选择的稳定值，否则裁定结果为空。
                    type = "切分";
                    String range = cell.elementStart() != null && cell.elementEnd() != null
                            ? cell.elementStart() + "," + cell.elementEnd()
                            : block.start() + ":" + block.end();
                    value = "切分 [" + range + ")";
                }
                values.add(new IntervalValue(
                        cell.annotatorId(),
                        cell.annotatorName(),
                        type,
                        value,
                        detailOf(annotations, cell.annotatorId(), block),
                        cell.covered(),
                        cell.elementStart(),
                        cell.elementEnd()));
            }
            AdjudicationRecord decision = decisions.get(conflictId);
            String selectedAnnotatorId = decision == null
                    ? null : selectedAnnotatorId(decision, values);
            conflicts.add(new IntervalConflict(
                    conflictId,
                    block.start(),
                    block.end(),
                    block.text() == null ? "" : block.text(),
                    IntervalAnnotationExtractor.DIFFERENCE_TYPE,
                    List.copyOf(values),
                    decision != null,
                    selectedAnnotatorId,
                    decision == null ? null : firstNonBlank(decision.result(), decision.valueA()),
                    decision == null ? null : decision.method(),
                    decision == null ? null : decision.reason()));
        }
        List<AnnotatorSummary> annotators = annotations.stream()
                .map(item -> new AnnotatorSummary(item.annotatorId(), item.annotatorName()))
                .toList();
        return AppResult.ok(new IntervalConflictList(
                        annotators,
                        result.agreement(),
                        result.difference(),
                        documentText,
                        List.copyOf(conflicts)),
                List.of("裁定区间冲突", "提交领域专家"));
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
        if (isBlank(command.conflictId())) {
            return AppResult.fail("缺少冲突编号");
        }
        if (isBlank(command.reason())) {
            return AppResult.fail("请填写裁定理由");
        }
        TaskRound round = currentRound(command.taskId(), command.documentId(), command.round());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        // 幂等保护：同一轮次内同一冲突只允许裁定一次，避免重复点击生成多条记录。
        for (AdjudicationRecord existing : adjudicationRepository.findDecisionsByRound(round.roundId())) {
            if (command.conflictId().equals(existing.conflictId())) {
                return AppResult.fail(DUPLICATE_DECISION);
            }
        }
        AdjudicationRecord record = new AdjudicationRecord(
                null,
                command.taskId(),
                command.documentId(),
                command.round(),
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
                command.expertReplyId());
        try {
            adjudicationRepository.saveDecision(record);
        } catch (DataConflictException conflict) {
            return AppResult.fail(conflict.getMessage());
        }
        return AppResult.ok(null, List.of("继续裁定", "查看未裁定项"));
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
        AnnotationTask task = access.task();
        String documentId = task.documentIds() == null || task.documentIds().isEmpty()
                ? null : task.documentIds().get(0);
        ExpertQuestion question = new ExpertQuestion(
                null,
                command.taskId(),
                documentId,
                command.conflictId(),
                command.expertId(),
                questionContent(command),
                QuestionStatus.PENDING,
                LocalDateTime.now(),
                null);
        String questionId = adjudicationRepository.saveExpertQuestion(question);
        return AppResult.ok(new ExpertQuestionCreated(questionId), List.of("查看待回复问题"));
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<ExpertQuestionView>> expertQuestions(
            String credential, String status, Integer page, Integer size) {
        AuthAttempt auth = authenticate(credential, IdentityType.EXPERT, EXPERT_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        QuestionStatus questionStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                questionStatus = QuestionStatus.valueOf(status);
            } catch (IllegalArgumentException ex) {
                return AppResult.fail("问题状态不正确");
            }
        }
        int pageNo = page == null || page <= 0 ? 1 : page;
        int pageSize = size == null || size <= 0 ? 20 : size;
        PageResult<ExpertQuestion> result = adjudicationRepository.findExpertQuestions(
                auth.actor().user().accountId(), questionStatus, pageNo, pageSize);
        List<ExpertQuestionView> records = result.records().stream()
                .map(this::toView)
                .toList();
        return AppResult.ok(new PageResult<>(records, result.total(), result.page(), result.size()));
    }

    @Transactional
    public AppResult<Void> replyExpert(String credential, ExpertReplyCommand command) {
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
        try {
            adjudicationRepository.saveExpertReply(reply);
            adjudicationRepository.updateQuestionStatus(command.questionId(), status);
        } catch (DataConflictException conflict) {
            return AppResult.fail(conflict.getMessage());
        }
        return AppResult.ok(null, List.of("查看待回复问题"));
    }

    @Transactional
    public AppResult<Void> reviewDiagram(String credential, DiagramReviewCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        TaskAccess access = arbiterTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        if (access.task().status() == TaskStatus.CONFIRMED) {
            return AppResult.fail(CONFIRMED_READONLY + "，不能继续审查图示");
        }
        if (isBlank(command.diagramId())) {
            return AppResult.fail("图示不存在");
        }
        // 前端展示的图示编号来自标注内容，不一定等于持久化图示主键；
        // 优先按编号查找，找不到时回退到当前轮次最新关系版本关联的图示。
        Diagram diagram = resolveDiagram(command);
        if (diagram == null) {
            return AppResult.fail("图示不存在");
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
                errors);
        adjudicationRepository.saveDiagramReview(review);
        return AppResult.ok(null, List.of("确认最终版本"));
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
        if (!identityRule.hasRole(auth.actor().account(), user.identity()) || !involvedInTask(task, user)) {
            return AppResult.fail("当前身份不能查看最终版本");
        }
        TaskRound round = finalRound(query.taskId(), query.documentId());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        Optional<FinalVersion> version = adjudicationRepository.findFinalVersionByRound(round.roundId(), VersionType.FINAL);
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

    @Transactional
    public AppResult<Void> finalConfirm(String credential, FinalConfirmCommand command) {
        AuthAttempt auth = authenticate(credential, IdentityType.ARBITER, ARBITER_FORBIDDEN);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        TaskAccess access = arbiterTask(command.taskId(), auth.actor().user().accountId());
        if (access.error() != null) {
            return AppResult.fail(access.error());
        }
        AnnotationTask task = access.task();
        if (task.status() == TaskStatus.CONFIRMED) {
            return AppResult.fail("任务已确认");
        }
        TaskRound round = finalRound(command.taskId(), command.documentId());
        if (round == null) {
            return AppResult.fail("当前轮次不存在");
        }
        List<AdjudicationRecord> decisions = adjudicationRepository.findDecisionsByRound(round.roundId());
        List<DiagramReview> reviews = adjudicationRepository.findDiagramReviews(
                command.taskId(), command.documentId());
        CutVersion unifiedCut = annotationRepository.findCutVersionByRound(round.roundId(), null).orElse(null);
        List<String> issues = adjudicationRule.checkFinalVersion(decisions, reviews, unifiedCut);
        if (issues != null && !issues.isEmpty()) {
            return AppResult.fail("存在未完成项：" + String.join("；", issues));
        }
        String cutVersionId = unifiedCut == null ? null : unifiedCut.versionId();
        String elementVersionId = cutVersionId == null ? null
                : annotationRepository.findLatestElementVersion(cutVersionId).orElse(null);
        String relationVersionId = elementVersionId == null ? null
                : annotationRepository.findLatestRelationVersion(elementVersionId).orElse(null);
        String diagramId = relationVersionId == null ? null
                : annotationRepository.findDiagramByRelationVersion(relationVersionId)
                        .map(Diagram::diagramId).orElse(null);
        LocalDateTime now = LocalDateTime.now();
        FinalVersion version = new FinalVersion(
                null,
                command.taskId(),
                command.documentId(),
                round.roundId(),
                VersionType.FINAL,
                cutVersionId,
                elementVersionId,
                relationVersionId,
                diagramId,
                task.guideVersion(),
                auth.actor().user().accountId(),
                now,
                "CONFIRMED");
        adjudicationRepository.saveFinalVersion(version);
        adjudicationRepository.confirmTask(command.taskId(), auth.actor().user().accountId(), now);
        return AppResult.ok(null,
                ACTIONS.resolve(TaskStatus.CONFIRMED, IdentityType.ARBITER));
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
        if (!accountId.equals(task.arbiterId())) {
            return new TaskAccess(null, ARBITER_FORBIDDEN);
        }
        return new TaskAccess(task, null);
    }

    private TaskRound currentRound(String taskId, String documentId, RoundType round) {
        if (round == null) {
            return null;
        }
        return taskRepository.findCurrentRound(taskId, documentId, round).orElse(null);
    }

    private Diagram resolveDiagram(DiagramReviewCommand command) {
        Diagram diagram = annotationRepository.findDiagram(command.diagramId()).orElse(null);
        if (diagram != null) {
            return diagram;
        }
        TaskRound round = currentRound(command.taskId(), command.documentId(), RoundType.STRUCTURED);
        if (round == null) {
            round = currentRound(command.taskId(), command.documentId(), RoundType.CUTTING);
        }
        if (round == null) {
            return null;
        }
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

    private TaskRound finalRound(String taskId, String documentId) {
        TaskRound structured = taskRepository.findCurrentRound(taskId, documentId, RoundType.STRUCTURED)
                .orElse(null);
        if (structured != null) {
            return structured;
        }
        return taskRepository.findCurrentRound(taskId, documentId, RoundType.CUTTING).orElse(null);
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

    private boolean involvedInTask(AnnotationTask task, LoginUser user) {
        return switch (user.identity()) {
            case ARBITER -> user.accountId().equals(task.arbiterId());
            case TASK_MANAGER -> user.accountId().equals(task.publisherId());
            case ANNOTATOR -> task.annotatorIds() != null && task.annotatorIds().contains(user.accountId());
            default -> false;
        };
    }

    private static QuestionStatus replyStatus(ExpertReplyCommand command) {
        if (Boolean.TRUE.equals(command.unanswerable())) {
            return QuestionStatus.UNANSWERABLE;
        }
        if (Boolean.TRUE.equals(command.needMore())) {
            return QuestionStatus.NEED_MORE;
        }
        return QuestionStatus.REPLIED;
    }

    private static String questionContent(ExpertQuestionCommand command) {
        List<String> parts = new ArrayList<>();
        if (command.guideClause() != null && !command.guideClause().isBlank()) {
            parts.add("指南条款：" + command.guideClause());
        }
        if (command.conflictLabel() != null && !command.conflictLabel().isBlank()) {
            parts.add("冲突标签：" + command.conflictLabel());
        }
        if (command.annotatorResults() != null && !command.annotatorResults().isBlank()) {
            parts.add("标注结果：" + command.annotatorResults());
        }
        if (command.note() != null && !command.note().isBlank()) {
            parts.add(command.note());
        }
        return String.join("\n", parts);
    }

    private static String replyContent(ExpertReplyCommand command) {
        List<String> parts = new ArrayList<>();
        if (command.conclusion() != null && !command.conclusion().isBlank()) {
            parts.add(command.conclusion());
        }
        if (command.reason() != null && !command.reason().isBlank()) {
            parts.add(command.reason());
        }
        if (Boolean.TRUE.equals(command.needMore())) {
            parts.add("需要补充材料");
        }
        if (Boolean.TRUE.equals(command.unanswerable())) {
            parts.add("无法判断");
        }
        return String.join("\n", parts);
    }

    private ExpertQuestionView toView(ExpertQuestion question) {
        String conflictLabel = contentPart(question.content(), "冲突标签");
        String guideClause = contentPart(question.content(), "指南条款");
        String annotatorResults = contentPart(question.content(), "标注结果");
        String replyContent = question.repliedAt() == null ? null
                : adjudicationRepository.findLatestExpertReply(question.questionId())
                        .map(ExpertReply::content).orElse(null);
        return new ExpertQuestionView(question.questionId(), question.taskId(), question.documentId(),
                question.conflictId(), question.expertId(), question.content(), question.status(),
                question.askedAt(), question.repliedAt(), question.questionId(),
                conflictLabel != null ? conflictLabel : question.conflictId(),
                guideClause, annotatorResults, replyContent);
    }

    private static String contentPart(String content, String label) {
        if (content == null || content.isBlank()) {
            return null;
        }
        String[] lines = content.contains("\n") ? content.split("\\n") : content.split("[；;]");
        for (String part : lines) {
            String value = part.trim();
            if (value.startsWith(label + "：") || value.startsWith(label + ":")) {
                return value.substring(label.length() + 1).trim();
            }
        }
        return null;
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

    private record Actor(LoginUser user, Account account) {
    }

    private record AuthAttempt(Actor actor, String error) {
    }
}
