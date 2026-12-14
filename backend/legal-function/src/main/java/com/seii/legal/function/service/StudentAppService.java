package com.seii.legal.function.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AnswerItem;
import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.AnswerTiming;
import com.seii.legal.data.entity.DifferenceItem;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Exercise;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.LearningRecord;
import com.seii.legal.data.entity.LearningStat;
import com.seii.legal.data.entity.PointScoreRow;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.entity.QuestionVersion;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.TeacherFeedback;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.data.repository.TeachingRepository;
import com.seii.legal.function.dto.student.AnswerDetailView;
import com.seii.legal.function.dto.student.AnswerDraftCommand;
import com.seii.legal.function.dto.student.AnswerDraftItem;
import com.seii.legal.function.dto.student.AnswerDraftResult;
import com.seii.legal.function.dto.student.AnswerDraftView;
import com.seii.legal.function.dto.student.AnswerItemView;
import com.seii.legal.function.dto.student.AnswerSubmitCommand;
import com.seii.legal.function.dto.student.DifferenceItemView;
import com.seii.legal.function.dto.student.ExerciseView;
import com.seii.legal.function.dto.student.LearningView;
import com.seii.legal.function.dto.student.MaterialReadCommand;
import com.seii.legal.function.dto.student.MaterialView;
import com.seii.legal.function.dto.student.PointStatView;
import com.seii.legal.function.dto.student.StudentAnswerItem;
import com.seii.legal.function.dto.student.StudentAnswersView;
import com.seii.legal.function.dto.student.StudentExerciseDetailView;
import com.seii.legal.function.dto.student.StudentExercisesView;
import com.seii.legal.function.dto.student.StudentMaterialsView;
import com.seii.legal.function.dto.student.StudentQuestionView;
import com.seii.legal.function.dto.student.SubmitAnswerResult;
import com.seii.legal.function.support.TeachingStatus;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.notification.NotificationService;
import com.seii.legal.rule.task.TaskRule;
import com.seii.legal.rule.teaching.TeachingRule;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StudentAppService {

    private static final String PUBLISHED = "已发布";
    private static final String DRAFT = "DRAFT";
    private static final int PAGE_SIZE = Integer.MAX_VALUE;

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final TeachingAdminRepository teachingAdminRepository;
    private final TeachingRepository teachingRepository;
    private final DocumentRepository documentRepository;
    private final FileRepository fileRepository;
    private final IdentityRule identityRule;
    private final TeachingRule teachingRule;
    private final TaskRule taskRule;
    private final ObjectMapper objectMapper;
    private final NotificationService notificationService;

    public StudentAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            TeachingAdminRepository teachingAdminRepository,
            TeachingRepository teachingRepository,
            DocumentRepository documentRepository,
            FileRepository fileRepository,
            IdentityRule identityRule,
            TeachingRule teachingRule,
            TaskRule taskRule,
            ObjectMapper objectMapper,
            NotificationService notificationService) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.teachingAdminRepository = teachingAdminRepository;
        this.teachingRepository = teachingRepository;
        this.documentRepository = documentRepository;
        this.fileRepository = fileRepository;
        this.identityRule = identityRule;
        this.teachingRule = teachingRule;
        this.taskRule = taskRule;
        this.objectMapper = objectMapper;
        this.notificationService = notificationService;
    }

    @Transactional(readOnly = true)
    public AppResult<StudentMaterialsView> materials(String credential) {
        return withClassStudent(credential, context -> {
            PageResult<LearningMaterial> page = teachingRepository.findMaterials(
                    context.classId(), PUBLISHED, 1, PAGE_SIZE);
            Map<String, String> pointNames = loadPointNames(context);
            List<MaterialView> materials = records(page).stream()
                    .map(material -> toMaterialView(context, material, pointNames))
                    .toList();
            return AppResult.ok(new StudentMaterialsView(materials));
        });
    }

    @Transactional
    public AppResult<Void> confirmMaterialRead(String credential, MaterialReadCommand command) {
        if (command == null || isBlank(command.materialId())) {
            return AppResult.fail("学习材料不能为空");
        }
        return withClassStudent(credential, context -> {
            LearningMaterial material = teachingRepository.findMaterial(command.materialId()).orElse(null);
            if (material == null) {
                return AppResult.fail("学习材料不存在");
            }
            if (context.classId() == null || !context.classId().equals(material.classId())) {
                return AppResult.fail("只能学习本班发布的学习材料");
            }
            if (!PUBLISHED.equals(material.status())) {
                return AppResult.fail("学习材料尚未发布");
            }
            LearningRecord existing = teachingRepository
                    .findLearningRecord(context.user().accountId(), material.materialId())
                    .orElse(null);
            int duration = (existing == null ? 0 : existing.durationSeconds())
                    + command.resolvedDuration();
            LocalDateTime readAt = command.readAt() != null
                    ? command.readAt() : LocalDateTime.now();
            teachingRepository.saveLearningRecord(new LearningRecord(
                    context.user().accountId(), material.materialId(), readAt, duration,
                    existing == null || existing.firstReadAt() == null ? readAt : existing.firstReadAt()));
            return AppResult.ok(null);
        });
    }

    @Transactional(readOnly = true)
    public AppResult<StudentExercisesView> exercises(String credential) {
        return withClassStudent(credential, context -> {
            PageResult<Exercise> page = teachingRepository.findExercises(
                    context.classId(), null, 1, PAGE_SIZE);
            LocalDateTime current = LocalDateTime.now();
            List<ExerciseView> exercises = new ArrayList<>();
            for (Exercise exercise : records(page)) {
                TeachingStatus.Status status = TeachingStatus.exercise(
                        exercise.status(), exercise.deadline(), current);
                // 已撤回/草稿的任务不应出现在学生端列表
                if (!TeachingStatus.EXERCISE_PUBLISHED.equals(status.code())
                        && !TeachingStatus.EXERCISE_CLOSED.equals(status.code())) {
                    continue;
                }
                List<AnswerRecord> answers = teachingRepository.findAnswers(
                        context.user().accountId(), exercise.exerciseId());
                boolean hasSubmitted = answers.stream()
                        .anyMatch(answer -> !TeachingStatus.isDraft(answer.status()));
                boolean hasDraft = !hasSubmitted && teachingRepository
                        .findAnswerDraft(context.user().accountId(), exercise.exerciseId())
                        .isPresent();
                TeachingStatus.Status completion = TeachingStatus.completion(
                        answers, hasDraft, exercise.deadline(), current);
                long remainingSeconds = exercise.deadline() == null ? 0
                        : Math.max(0, Duration.between(current, exercise.deadline()).getSeconds());
                boolean overdue = TeachingStatus.isClosed(exercise.deadline(), current);
                exercises.add(new ExerciseView(
                        exercise.exerciseId(),
                        exercise.name(),
                        exercise.deadline(),
                        exercise.allowRedo(),
                        exercise.status(),
                        status.code(),
                        status.label(),
                        completion.label(),
                        completion.code(),
                        completion.label(),
                        remainingSeconds,
                        overdue,
                        exercise.createdAt(),
                        exercise.description(),
                        exercise.guideVersion()));
            }
            return AppResult.ok(new StudentExercisesView(exercises));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<StudentExerciseDetailView> exerciseDetail(String credential, String exerciseId) {
        return withClassStudent(credential, context -> {
            Exercise exercise = findOwnedExercise(context, exerciseId);
            if (exercise == null) {
                return AppResult.fail("练习任务不存在");
            }
            if (!isPublished(exercise.status())) {
                return AppResult.fail("练习任务尚未发布");
            }
            List<Question> questions = loadQuestions(exercise);
            if (questions == null) {
                return AppResult.fail("题目不存在");
            }
            LocalDateTime current = LocalDateTime.now();
            TeachingStatus.Status status = TeachingStatus.exercise(
                    exercise.status(), exercise.deadline(), current);
            boolean showStandard = exercise.answersPublished()
                    || TeachingStatus.isClosed(exercise.deadline(), current);
            Map<String, Document> documents = loadDocuments(questions);
            List<StudentQuestionView> views = questions.stream()
                    .map(question -> toQuestionView(question, documents, showStandard))
                    .toList();
            List<AnswerRecord> answers = teachingRepository.findAnswers(
                    context.user().accountId(), exercise.exerciseId());
            int attemptCount = (int) answers.stream()
                    .filter(answer -> !TeachingStatus.isDraft(answer.status()))
                    .count();
            long remainingSeconds = exercise.deadline() == null ? 0
                    : Math.max(0, Duration.between(current, exercise.deadline()).getSeconds());
            return AppResult.ok(new StudentExerciseDetailView(
                    exercise.exerciseId(),
                    exercise.name(),
                    exercise.deadline(),
                    exercise.allowRedo(),
                    exercise.status(),
                    status.code(),
                    status.label(),
                    TeachingStatus.isClosed(exercise.deadline(), current),
                    remainingSeconds,
                    attemptCount > 0,
                    attemptCount,
                    views,
                    exercise.description(),
                    exercise.guideVersion()));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<AnswerDraftView> draft(String credential, String exerciseId) {
        if (isBlank(exerciseId)) {
            return AppResult.fail("请求参数不能为空");
        }
        return withClassStudent(credential, context -> {
            AnswerRecord draft = teachingRepository
                    .findAnswerDraft(context.user().accountId(), exerciseId).orElse(null);
            if (draft == null) {
                return AppResult.ok(new AnswerDraftView(List.of(), null));
            }
            try {
                List<AnswerDraftItem> items = objectMapper.readValue(
                        draft.answer() == null ? "[]" : draft.answer(),
                        new TypeReference<List<AnswerDraftItem>>() {});
                return AppResult.ok(new AnswerDraftView(items, draft.submittedAt()));
            } catch (JsonProcessingException exception) {
                return AppResult.ok(new AnswerDraftView(List.of(), draft.submittedAt()));
            }
        });
    }

    @Transactional
    public AppResult<AnswerDraftResult> saveDraft(String credential, AnswerDraftCommand command) {
        if (command == null || isBlank(command.exerciseId())) {
            return AppResult.fail("请求参数不能为空");
        }
        return withClassStudent(credential, context -> {
            Exercise exercise = findOwnedExercise(context, command.exerciseId());
            if (exercise == null) {
                return AppResult.fail("练习任务不存在");
            }
            LocalDateTime savedAt = LocalDateTime.now();
            AnswerRecord draft = new AnswerRecord(
                    null,
                    exercise.exerciseId(),
                    context.user().accountId(),
                    null,
                    toJson(command.answers()),
                    savedAt,
                    0,
                    DRAFT,
                    null,
                    null);
            teachingRepository.saveAnswerDraft(draft);
            return AppResult.ok(new AnswerDraftResult(savedAt));
        });
    }

    @Transactional
    public AppResult<SubmitAnswerResult> submit(String credential, AnswerSubmitCommand command) {
        if (command == null || isBlank(command.exerciseId())) {
            return AppResult.fail("请求参数不能为空");
        }
        if (isBlank(command.requestId())) {
            return AppResult.fail("请求标识不能为空");
        }
        return withClassStudent(credential, context -> {
            Exercise exercise = findOwnedExercise(context, command.exerciseId());
            if (exercise == null) {
                return AppResult.fail("练习任务不存在");
            }
            if (!isPublished(exercise.status())) {
                return AppResult.fail("练习任务尚未发布");
            }
            // FR-EX-12 / FR-ANS-04：教师发布答案后关闭提交入口，已提交记录保留。
            if (exercise.answersPublished()) {
                return AppResult.fail("答案已发布，不能继续提交");
            }
            LocalDateTime submittedAt = LocalDateTime.now();
            if (!taskRule.canSubmit(exercise.deadline(), submittedAt)) {
                return AppResult.fail("练习任务已截止");
            }
            // 幂等重放：同一个 requestId 已经落库时直接返回原结果，绝不重算分数、覆盖教师批改或重写用时。
            Optional<AnswerRecord> replayed = teachingRepository.findAnswerByRequest(
                    context.user().accountId(), command.requestId());
            if (replayed.isPresent() && !TeachingStatus.isDraft(replayed.get().status())) {
                AnswerRecord existing = replayed.get();
                List<Question> replayQuestions = loadQuestions(exercise);
                if (replayQuestions == null) {
                    return AppResult.fail("题目不存在");
                }
                Map<String, Question> replayById = new HashMap<>();
                for (Question question : replayQuestions) {
                    replayById.put(question.questionId(), question);
                }
                List<AnswerItem> replayItems = teachingRepository.findAnswerItems(existing.answerId());
                List<DifferenceItem> replayDifferences = teachingRepository.findDifferences(
                        existing.answerId(), null);
                TeachingStatus.Status replayStatus = TeachingStatus.answer(existing.status());
                boolean replayShowStandard = exercise.answersPublished()
                        || TeachingStatus.isClosed(exercise.deadline(), submittedAt);
                Map<String, Document> replayDocuments = loadDocuments(replayQuestions);
                long replayDuration = teachingRepository.findAnswerTiming(existing.answerId())
                        .map(AnswerTiming::durationSeconds).orElse(0L);
                return AppResult.ok(new SubmitAnswerResult(
                        existing.answerId(),
                        existing.score(),
                        existing.status(),
                        replayStatus.code(),
                        replayStatus.label(),
                        toDifferenceViews(replayDifferences, replayShowStandard),
                        systemFeedback(replayStatus, replayDifferences, replayShowStandard),
                        List.copyOf(toItemViews(
                                replayItems, replayById, replayDocuments,
                                replayShowStandard, replayStatus)),
                        replayDuration));
            }
            List<AnswerRecord> previousAnswers = teachingRepository.findAnswers(
                    context.user().accountId(), exercise.exerciseId());
            boolean alreadySubmitted = previousAnswers.stream()
                    .anyMatch(answer -> !TeachingStatus.isDraft(answer.status()));
            if (alreadySubmitted && !exercise.allowRedo()) {
                return AppResult.fail("该练习不允许重做");
            }
            List<Question> questions = loadQuestions(exercise);
            if (questions == null) {
                return AppResult.fail("题目不存在");
            }
            Map<String, String> answerContents = answerContents(command.answers());
            List<Double> scores = new ArrayList<>();
            List<DifferenceItem> differences = new ArrayList<>();
            List<AnswerItem> items = new ArrayList<>();
            String status = TeachingStatus.ANSWER_SUBMITTED;
            Double average = null;
            try {
                for (Question question : questions) {
                    String answerContent = answerContents.getOrDefault(question.questionId(), "");
                    TeachingRule.Score score = teachingRule.score(
                            answerContent, standardAnswer(question), question.type());
                    double total = score == null ? 0.0 : score.total();
                    List<DifferenceItem> itemDifferences = score == null || score.differenceItems() == null
                            ? List.of() : score.differenceItems();
                    scores.add(total);
                    differences.addAll(itemDifferences);
                    items.add(new AnswerItem(null, null, question.questionId(), answerContent,
                            total, itemDifferences, question.version()));
                }
                average = TeachingStatus.round1(teachingRule.average(scores));
            } catch (RuntimeException exception) {
                status = TeachingStatus.ANSWER_PENDING_REVIEW;
                items.clear();
                for (Question question : questions) {
                    items.add(new AnswerItem(null, null, question.questionId(),
                            answerContents.getOrDefault(question.questionId(), ""), 0.0, List.of(),
                            question.version()));
                }
            }
            AnswerRecord answer = new AnswerRecord(
                    null,
                    exercise.exerciseId(),
                    context.user().accountId(),
                    null,
                    toJson(command.answers()),
                    submittedAt,
                    0,
                    status,
                    // 教师反馈独立存放在 teacher_feedback；answer.feedback 不再充当系统反馈。
                    null,
                    null);
            String answerId = teachingRepository.saveAnswer(answer, command.requestId());
            teachingRepository.updateAnswerScore(answerId, average == null ? 0.0 : average);
            teachingRepository.saveDifference(answerId, differences);
            teachingRepository.saveAnswerItems(answerId, items);
            LocalDateTime startedAt = command.startedAt();
            long duration = command.durationSeconds() != null ? Math.max(0, command.durationSeconds())
                    : startedAt == null ? 0 : Math.max(0, Duration.between(startedAt, submittedAt).getSeconds());
            teachingRepository.saveAnswerTiming(
                    new AnswerTiming(answerId, startedAt, submittedAt, duration));
            teachingRepository.deleteAnswerDraft(context.user().accountId(), exercise.exerciseId());
            if (TeachingStatus.ANSWER_PENDING_REVIEW.equals(status) && !isBlank(exercise.teacherId())) {
                notificationService.sendInApp(exercise.teacherId(),
                        "学生作答自动比对失败，请批改", "AUTO_COMPARE_FAILED");
            }
            TeachingStatus.Status answerStatus = TeachingStatus.answer(status);
            Map<String, Question> byId = new HashMap<>();
            for (Question question : questions) {
                byId.put(question.questionId(), question);
            }
            Map<String, Document> documents = loadDocuments(questions);
            boolean showStandard = exercise.answersPublished()
                    || TeachingStatus.isClosed(exercise.deadline(), submittedAt);
            List<AnswerItemView> itemViews = toItemViews(
                    items, byId, documents, showStandard, answerStatus);
            return AppResult.ok(new SubmitAnswerResult(
                    answerId,
                    average,
                    status,
                    answerStatus.code(),
                    answerStatus.label(),
                    toDifferenceViews(differences, showStandard),
                    systemFeedback(answerStatus, differences, showStandard),
                    List.copyOf(itemViews),
                    duration));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<StudentAnswersView> answers(String credential, String exerciseId) {
        return withAnswerStudent(credential, context -> {
            List<AnswerRecord> answers = new ArrayList<>(teachingRepository.findAnswers(
                    context.user().accountId(), exerciseId));
            answers.sort(Comparator.comparing(
                    AnswerRecord::submittedAt, Comparator.nullsLast(Comparator.reverseOrder())));
            List<StudentAnswerItem> items = answers.stream()
                    .map(this::toStudentAnswerItem)
                    .toList();
            return AppResult.ok(new StudentAnswersView(items));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<AnswerDetailView> answerDetail(String credential, String answerId) {
        return withAnswerStudent(credential, context -> {
            AnswerRecord answer = teachingRepository.findAnswer(answerId).orElse(null);
            if (answer == null) {
                return AppResult.fail("作答记录不存在");
            }
            if (!context.user().accountId().equals(answer.studentId())) {
                return AppResult.fail("无权查看该作答记录");
            }
            List<DifferenceItem> differences = teachingRepository.findDifferences(answerId, null);
            if (differences == null) {
                differences = List.of();
            }
            Exercise exercise = findOwnedExercise(context, answer.exerciseId());
            List<Question> questions = exercise == null ? List.of() : loadQuestions(exercise);
            if (questions == null) {
                questions = List.of();
            }
            Map<String, Question> byId = new HashMap<>();
            for (Question question : questions) {
                byId.put(question.questionId(), question);
            }
            boolean showStandard = exercise != null && (exercise.answersPublished()
                    || TeachingStatus.isClosed(exercise.deadline(), LocalDateTime.now()));
            List<AnswerItem> records = teachingRepository.findAnswerItems(answerId);
            TeachingStatus.Status status = TeachingStatus.answer(answer.status());
            List<AnswerItemView> items = toItemViews(
                    records, byId, loadDocuments(questions), showStandard, status);
            TeacherFeedback teacherFeedback = teachingRepository.findTeacherFeedback(answerId).orElse(null);
            AnswerTiming timing = teachingRepository.findAnswerTiming(answerId).orElse(null);
            AnswerDetailView view = new AnswerDetailView(
                    answer,
                    status.code(),
                    status.label(),
                    List.copyOf(items),
                    toDifferenceViews(differences, showStandard),
                    // 系统反馈只根据自动比对结果（差异）生成，不读取教师反馈内容。
                    systemFeedback(status, differences, showStandard),
                    teacherFeedback,
                    timing,
                    timing == null ? 0L : Math.max(0, timing.durationSeconds()));
            if (teacherFeedback == null) {
                return new AppResult<>(true, "教师还没有填写反馈", view, List.of("等待教师反馈"));
            }
            return AppResult.ok(view);
        });
    }

    @Transactional(readOnly = true)
    public AppResult<LearningView> learning(
            String credential,
            String pointId,
            String exerciseId,
            LocalDateTime from,
            LocalDateTime to) {
        return withAnswerStudent(credential, context -> {
            Map<String, String> pointNames = loadPointNames(context);
            List<MaterialView> materials = new ArrayList<>();
            if (context.classId() != null) {
                PageResult<LearningMaterial> page = teachingRepository.findMaterials(
                        context.classId(), PUBLISHED, 1, PAGE_SIZE);
                for (LearningMaterial material : records(page)) {
                    if (!isBlank(pointId) && (material.pointIds() == null
                            || !material.pointIds().contains(pointId))) {
                        continue;
                    }
                    MaterialView view = toMaterialView(context, material, pointNames);
                    // 学习材料记录同样受时间区间筛选约束（按最后学习时间）
                    if (!withinRange(view.readAt(), from, to)) {
                        continue;
                    }
                    materials.add(view);
                }
            }
            // 知识点过滤与作答记录对齐：以“本次作答实际涉及的题目”为准，
            // 而不是“该练习里存在某知识点的题目”，避免未作答的题目把记录带进来。
            Set<String> pointQuestionIds = isBlank(pointId)
                    ? null : questionIdsWithPoint(context.classId(), pointId);
            List<AnswerRecord> answers = new ArrayList<>();
            for (AnswerRecord answer : teachingRepository.findAnswers(
                    context.user().accountId(), exerciseId)) {
                if (pointQuestionIds != null && !answerTouchesPoint(answer, pointQuestionIds)) {
                    continue;
                }
                LocalDateTime submittedAt = answer.submittedAt();
                if (submittedAt == null) {
                    continue;
                }
                if (from != null && submittedAt.isBefore(from)) {
                    continue;
                }
                if (to != null && submittedAt.isAfter(to)) {
                    continue;
                }
                answers.add(answer);
            }
            answers.sort(Comparator.comparing(
                    AnswerRecord::submittedAt, Comparator.nullsLast(Comparator.reverseOrder())));
            List<StudentAnswerItem> answerItems = answers.stream()
                    .map(this::toStudentAnswerItem)
                    .toList();
            LearningStat stat = teachingRepository.findLearningStat(
                    context.user().accountId(), context.classId(), pointId, exerciseId, from, to);
            if (!isBlank(pointId) && answers.isEmpty()) {
                stat = null;
            }
            // 无作答时不返回 0 分占位，避免页面把“没有记录”当成“0 分”。
            if (stat != null && stat.practiceCount() <= 0) {
                stat = null;
            }
            List<LearningStat> stats = stat == null ? List.of() : List.of(stat);

            Map<String, List<PointScoreRow>> rowsByPoint = new LinkedHashMap<>();
            for (PointScoreRow row : teachingRepository.findPointScoreRows(
                    context.user().accountId(), context.classId(), exerciseId, from, to)) {
                rowsByPoint.computeIfAbsent(row.pointId(), key -> new ArrayList<>()).add(row);
            }
            List<PointStatView> points = new ArrayList<>();
            for (Map.Entry<String, List<PointScoreRow>> entry : rowsByPoint.entrySet()) {
                List<PointScoreRow> rows = entry.getValue();
                double best = rows.stream().mapToDouble(PointScoreRow::score).max().orElse(0);
                PointScoreRow latest = rows.get(rows.size() - 1);
                points.add(new PointStatView(
                        entry.getKey(),
                        pointNames.getOrDefault(entry.getKey(), entry.getKey()),
                        rows.size(),
                        TeachingStatus.round1(best),
                        TeachingStatus.round1(latest.score()),
                        TeachingStatus.answer(latest.status()).label()));
            }
            if (!isBlank(pointId)) {
                points.removeIf(point -> !pointId.equals(point.pointId()));
            }
            points.sort(Comparator.comparing(PointStatView::bestScore,
                    Comparator.nullsLast(Comparator.naturalOrder())));
            return AppResult.ok(new LearningView(List.copyOf(materials), List.copyOf(answerItems),
                    stats, List.copyOf(points)));
        });
    }

    private <T> AppResult<T> withClassStudent(
            String credential,
            Function<StudentContext, AppResult<T>> action) {
        return withAuthenticatedStudent(credential, user -> {
            TeachingClass teachingClass = teachingAdminRepository
                    .findClassByStudentId(user.accountId())
                    .orElse(null);
            if (teachingClass == null) {
                return AppResult.fail("学生尚未加入班级");
            }
            if (identityRule.resolveScope(user, null, teachingClass.classId()) != DataScope.OWN_CLASS) {
                return AppResult.fail("当前身份不能查看该数据");
            }
            return action.apply(new StudentContext(user, teachingClass));
        });
    }

    private <T> AppResult<T> withAnswerStudent(
            String credential,
            Function<StudentContext, AppResult<T>> action) {
        return withAuthenticatedStudent(credential, user -> {
            if (identityRule.resolveScope(user, null, null) != DataScope.OWN_ANSWERS) {
                return AppResult.fail("当前身份不能查看该数据");
            }
            TeachingClass teachingClass = teachingAdminRepository
                    .findClassByStudentId(user.accountId())
                    .orElse(null);
            return action.apply(new StudentContext(user, teachingClass));
        });
    }

    private <T> AppResult<T> withAuthenticatedStudent(
            String credential,
            Function<LoginUser, AppResult<T>> action) {
        Optional<LoginUser> session = sessionRepository.findByCredential(credential);
        if (session.isEmpty()) {
            return AppResult.fail("登录已失效，请重新登录");
        }
        LoginUser user = session.get();
        Optional<Account> found = accountRepository.findById(user.accountId());
        if (found.isEmpty()) {
            return AppResult.fail("账号不存在");
        }
        Account account = found.get();
        if (!identityRule.isEnabled(account)) {
            return AppResult.fail("账号已停用，请联系管理员");
        }
        if (!IdentityType.STUDENT.equals(user.identity())
                || !identityRule.hasRole(account, IdentityType.STUDENT)) {
            return AppResult.fail("只有学生可以访问");
        }
        return action.apply(user);
    }

    private Exercise findOwnedExercise(StudentContext context, String exerciseId) {
        if (isBlank(exerciseId)) {
            return null;
        }
        Exercise exercise = teachingRepository.findExercise(exerciseId).orElse(null);
        if (exercise == null || context.classId() == null
                || !context.classId().equals(exercise.classId())) {
            return null;
        }
        return exercise;
    }

    private static boolean isPublished(String status) {
        return PUBLISHED.equals(status) || "PUBLISHED".equalsIgnoreCase(status);
    }

    /** 找出包含指定知识点的题目，用于学习记录的按知识点过滤。 */
    private Set<String> questionIdsWithPoint(String classId, String pointId) {
        if (isBlank(classId) || isBlank(pointId)) {
            return Set.of();
        }
        return teachingRepository.findQuestions(classId, pointId, 1, PAGE_SIZE)
                .records().stream()
                .filter(question -> question.pointIds() != null
                        && question.pointIds().contains(pointId))
                .map(Question::questionId)
                .collect(java.util.stream.Collectors.toSet());
    }

    /**
     * 判断一条作答是否真的涉及该知识点的题目：
     * 优先看本次作答的逐题明细；旧数据没有明细时才回退到练习包含的题目。
     */
    private boolean answerTouchesPoint(AnswerRecord answer, Set<String> pointQuestionIds) {
        if (pointQuestionIds == null || pointQuestionIds.isEmpty()) {
            return false;
        }
        List<AnswerItem> items = teachingRepository.findAnswerItems(answer.answerId());
        if (!items.isEmpty()) {
            return items.stream().anyMatch(item -> item.questionId() != null
                    && pointQuestionIds.contains(item.questionId()));
        }
        Exercise exercise = teachingRepository.findExercise(answer.exerciseId()).orElse(null);
        return exercise != null && exercise.questionIds() != null
                && exercise.questionIds().stream().anyMatch(pointQuestionIds::contains);
    }

    private List<Question> loadQuestions(Exercise exercise) {        PageResult<Question> page = teachingRepository.findQuestions(
                exercise.classId(), null, 1, PAGE_SIZE);
        Map<String, Question> byId = new HashMap<>();
        for (Question question : records(page)) {
            byId.put(question.questionId(), question);
        }
        List<String> questionIds = exercise.questionIds() == null ? List.of() : exercise.questionIds();
        List<Question> questions = new ArrayList<>();
        for (String questionId : questionIds) {
            Question question = byId.get(questionId);
            if (question == null) {
                return null;
            }
            questions.add(question);
        }
        return questions;
    }

    private Map<String, String> loadPointNames(StudentContext context) {
        Map<String, String> pointNames = new HashMap<>();
        if (context != null && context.classId() != null && context.teachingClass() != null) {
            PageResult<KnowledgePoint> pointPage = teachingRepository.findKnowledgePoints(
                    context.teachingClass().teacherId(), null, 1, PAGE_SIZE);
            for (KnowledgePoint point : records(pointPage)) {
                pointNames.put(point.pointId(), point.name());
            }
        }
        return pointNames;
    }

    private MaterialView toMaterialView(
            StudentContext context, LearningMaterial material, Map<String, String> pointNameMap) {
        LearningRecord record = teachingRepository
                .findLearningRecord(context.user().accountId(), material.materialId())
                .orElse(null);
        StoredFile file = isBlank(material.fileId()) ? null
                : fileRepository.find(material.fileId()).orElse(null);
        boolean studied = record != null;
        List<String> pointIds = material.pointIds() == null ? List.of() : material.pointIds();
        List<String> pointNames = pointIds.stream()
                .map(id -> pointNameMap == null ? id : pointNameMap.getOrDefault(id, id))
                .toList();
        return new MaterialView(
                material.materialId(),
                material.title(),
                material.type(),
                material.content(),
                material.guideVersion(),
                pointIds,
                pointNames,
                material.fileId(),
                file == null ? null : file.fileName(),
                file == null ? null : file.format(),
                material.classId(),
                context.teachingClass() == null ? null : context.teachingClass().name(),
                material.status(),
                material.publishedAt(),
                studied,
                studied ? "已学习" : "未学习",
                record == null ? 0L : Math.max(0, record.durationSeconds()),
                record == null ? null : record.readAt(),
                record == null ? null : record.firstReadAt());
    }

    private Map<String, Document> loadDocuments(List<Question> questions) {
        Map<String, Document> documents = new HashMap<>();
        if (questions == null) {
            return documents;
        }
        for (Question question : questions) {
            String documentId = question.documentId();
            if (!isBlank(documentId) && !documents.containsKey(documentId)) {
                documentRepository.findById(documentId)
                        .ifPresent(document -> documents.put(documentId, document));
            }
        }
        return documents;
    }

    private StudentQuestionView toQuestionView(
            Question question, Map<String, Document> documents, boolean showStandard) {
        Document document = isBlank(question.documentId())
                ? null : documents.get(question.documentId());
        return new StudentQuestionView(
                question.questionId(),
                question.type(),
                question.stem(),
                question.documentId(),
                document == null ? null : document.title(),
                document == null ? null : document.content(),
                document == null ? null : document.reasonText(),
                question.difficulty(),
                question.pointIds(),
                question.options(),
                showStandard ? displayStandard(question) : null);
    }

    private StudentAnswerItem toStudentAnswerItem(AnswerRecord answer) {
        TeachingStatus.Status status = TeachingStatus.answer(answer.status());
        AnswerTiming timing = teachingRepository.findAnswerTiming(answer.answerId()).orElse(null);
        return new StudentAnswerItem(
                answer.answerId(),
                answer.exerciseId(),
                answer.submittedAt(),
                TeachingStatus.scoreOrNull(answer.score(), answer.status()),
                answer.status(),
                status.code(),
                status.label(),
                timing == null ? 0L : Math.max(0, timing.durationSeconds()));
    }

    private List<AnswerItemView> toItemViews(
            List<AnswerItem> records,
            Map<String, Question> byId,
            Map<String, Document> documents,
            boolean showStandard,
            TeachingStatus.Status answerStatus) {
        List<AnswerItemView> views = new ArrayList<>();
        if (records == null) {
            return views;
        }
        boolean scored = TeachingStatus.ANSWER_GRADED.equals(answerStatus.code())
                || TeachingStatus.ANSWER_SUBMITTED.equals(answerStatus.code());
        for (AnswerItem item : records) {
            Question question = byId.get(item.questionId());
            Document document = question == null || isBlank(question.documentId())
                    ? null : documents.get(question.documentId());
            String standard = item.questionVersion() > 0
                    ? versionedStandard(item.questionId(), item.questionVersion()) : null;
            if (standard == null && question != null) {
                standard = displayStandard(question);
            }
            views.add(new AnswerItemView(
                    item.questionId(),
                    question == null ? null : question.type(),
                    question == null ? null : question.stem(),
                    item.answer(),
                    scored ? item.score() : null,
                    showStandard ? toDifferenceViews(item.differences()) : List.of(),
                    showStandard ? standard : null,
                    item.questionVersion(),
                    question == null ? null : question.documentId(),
                    document == null ? null : document.title(),
                    document == null ? null : document.content(),
                    document == null ? null : document.reasonText()));
        }
        return views;
    }

    private List<DifferenceItemView> toDifferenceViews(List<DifferenceItem> differences) {
        if (differences == null || differences.isEmpty()) {
            return List.of();
        }
        List<DifferenceItemView> views = new ArrayList<>();
        for (DifferenceItem difference : differences) {
            if (difference == null) {
                continue;
            }
            views.add(new DifferenceItemView(
                    difference.type(),
                    difference.object(),
                    difference.valueA(),
                    difference.valueB(),
                    difference.note(),
                    difference.startOffset(),
                    difference.endOffset()));
        }
        return views;
    }

    /** 标准答案未发布时，差异列表整体不返回，避免 standardValue / 一致度提前泄露。 */
    private List<DifferenceItemView> toDifferenceViews(List<DifferenceItem> differences, boolean showStandard) {
        return showStandard ? toDifferenceViews(differences) : List.of();
    }

    private Map<String, String> answerContents(List<AnswerDraftItem> answers) {
        Map<String, String> contents = new HashMap<>();
        if (answers == null) {
            return contents;
        }
        for (AnswerDraftItem answer : answers) {
            if (answer != null && answer.questionId() != null) {
                contents.put(answer.questionId(), answer.content() == null ? "" : answer.content());
            }
        }
        return contents;
    }

    private String standardAnswer(Question question) {
        if (question.standardJson() != null && !question.standardJson().isBlank()) {
            return question.standardJson();
        }
        return question.answer() == null ? "" : question.answer();
    }

    private String displayStandard(Question question) {
        if (question.answer() != null && !question.answer().isBlank()) {
            return question.answer();
        }
        return standardAnswer(question);
    }

    private String versionedStandard(String questionId, int questionVersion) {
        if (questionVersion <= 0) {
            return null;
        }
        return teachingRepository.findQuestionVersion(questionId, questionVersion)
                .map(QuestionVersion::standardAnswer)
                .filter(answer -> answer != null && !answer.isBlank())
                .orElse(null);
    }

    private String toJson(List<AnswerDraftItem> answers) {
        try {
            return objectMapper.writeValueAsString(answers == null ? List.of() : answers);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("作答内容保存失败");
        }
    }

    /** 系统反馈只由自动比对生成；教师反馈从 teacherFeedback 独立返回。 */
    private String systemFeedback(TeachingStatus.Status answerStatus, List<DifferenceItem> differences) {
        if (TeachingStatus.ANSWER_PENDING_REVIEW.equals(answerStatus.code())) {
            return "自动比对失败，待教师批改";
        }
        return systemFeedback(differences);
    }

    /** 答案未发布时只告诉学生“发布后可看差异”，不返回差异数量或标准值。 */
    private String systemFeedback(TeachingStatus.Status answerStatus, List<DifferenceItem> differences, boolean showStandard) {
        if (TeachingStatus.ANSWER_PENDING_REVIEW.equals(answerStatus.code())) {
            return "自动比对失败，待教师批改";
        }
        if (!showStandard) {
            return "标准答案发布后可查看差异";
        }
        return systemFeedback(differences);
    }

    private String systemFeedback(List<DifferenceItem> differences) {
        if (differences == null || differences.isEmpty()) {
            return "自动比对未发现差异";
        }
        return "自动比对发现 " + differences.size() + " 项差异";
    }

    private boolean withinRange(LocalDateTime value, LocalDateTime from, LocalDateTime to) {
        if (from == null && to == null) {
            return true;
        }
        if (value == null) {
            return false;
        }
        if (from != null && value.isBefore(from)) {
            return false;
        }
        return to == null || !value.isAfter(to);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private <T> List<T> records(PageResult<T> page) {
        if (page == null || page.records() == null) {
            return List.of();
        }
        return page.records();
    }

    private record StudentContext(LoginUser user, TeachingClass teachingClass) {
        String classId() {
            return teachingClass == null ? null : teachingClass.classId();
        }
    }
}
