package com.seii.legal.function.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.QuestionStatus;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.enums.VersionType;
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
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskRound;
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
import com.seii.legal.function.dto.analytics.AnalyticsViews.AgreementView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AiActionStat;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AiAdoption;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AiAnnotatorStat;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AiUsage;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotatorFeedbackOverview;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotatorFeedbackView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotatorProfile;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotationAnalyticsView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotationOverview;
import com.seii.legal.function.dto.analytics.AnalyticsViews.ConflictTypeCount;
import com.seii.legal.function.dto.analytics.AnalyticsViews.DecisionStats;
import com.seii.legal.function.dto.analytics.AnalyticsViews.ErrorTypeCount;
import com.seii.legal.function.dto.analytics.AnalyticsViews.FeedbackAiAction;
import com.seii.legal.function.dto.analytics.AnalyticsViews.FeedbackHint;
import com.seii.legal.function.dto.analytics.AnalyticsViews.GraphMetrics;
import com.seii.legal.function.dto.analytics.AnalyticsViews.Heatmap;
import com.seii.legal.function.dto.analytics.AnalyticsViews.HeatmapCell;
import com.seii.legal.function.dto.analytics.AnalyticsViews.HeatmapStudent;
import com.seii.legal.function.dto.analytics.AnalyticsViews.KnowledgePointStat;
import com.seii.legal.function.dto.analytics.AnalyticsViews.KnowledgeTrend;
import com.seii.legal.function.dto.analytics.AnalyticsViews.LabelCount;
import com.seii.legal.function.dto.analytics.AnalyticsViews.ModelUsage;
import com.seii.legal.function.dto.analytics.AnalyticsViews.PointRef;
import com.seii.legal.function.dto.analytics.AnalyticsViews.QualityMetrics;
import com.seii.legal.function.dto.analytics.AnalyticsViews.QuestionTypeStat;
import com.seii.legal.function.dto.analytics.AnalyticsViews.RecentSubmission;
import com.seii.legal.function.dto.analytics.AnalyticsViews.Recommendation;
import com.seii.legal.function.dto.analytics.AnalyticsViews.RelationTypeCount;
import com.seii.legal.function.dto.analytics.AnalyticsViews.ReviewPriority;
import com.seii.legal.function.dto.analytics.AnalyticsViews.StageAgreement;
import com.seii.legal.function.dto.analytics.AnalyticsViews.StudentAnalytics;
import com.seii.legal.function.dto.analytics.AnalyticsViews.TeachingAnalyticsView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.TeachingOverview;
import com.seii.legal.function.dto.analytics.AnalyticsViews.TrendPoint;
import com.seii.legal.function.support.AiSuggestionKeys;
import com.seii.legal.function.support.AiSuggestionKeys.CutKey;
import com.seii.legal.function.support.AiSuggestionKeys.ElementKey;
import com.seii.legal.function.support.AiSuggestionKeys.RelationKey;
import com.seii.legal.function.support.AnnotationPayloadAdapter;
import com.seii.legal.function.support.AnnotationPayloadAdapter.AnnotationContent;
import com.seii.legal.function.support.IntervalAnnotationExtractor;
import com.seii.legal.function.support.RoundPolicy;
import com.seii.legal.function.support.TeachingStatus;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalBlock;
import com.seii.legal.rule.interval.IntervalPairAgreement;
import com.seii.legal.rule.interval.IntervalResult;
import com.seii.legal.rule.interval.IntervalRule;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 分析中心应用服务。
 *
 * <p>教学分析依赖现有教学作答与题目数据；标注质量分析依赖任务/轮次/提交/裁定/AI 会话记录。
 * 所有聚合都做了空值与异常兜底，避免单条脏数据导致整页失败。</p>
 */
@Service
public class AnalyticsAppService {

    private static final int MAX_FETCH = 10000;
    private static final int DEFAULT_THRESHOLD = 60;
    private static final double TREND_SLOPE_THRESHOLD = 2.0;

    private static final String EXERCISE_PUBLISHED = "PUBLISHED";
    private static final String EXERCISE_PUBLISHED_CN = "已发布";

    private static final List<String> QUESTION_TYPE_ORDER = List.of(
            "单选", "多选", "判断", "切分", "要素", "关系", "综合标注", "其他");

    private static final String ACTION_CUTTING = "CUTTING_ANNOTATE";
    private static final String ACTION_ELEMENT = "ELEMENT_ANNOTATE";
    private static final String ACTION_RELATION = "RELATION_ANNOTATE";
    private static final String ACTION_STRUCTURED = "STRUCTURED_ANNOTATE";
    private static final Set<String> ANNOTATION_AI_ACTIONS = Set.of(
            ACTION_CUTTING, ACTION_ELEMENT, ACTION_RELATION, ACTION_STRUCTURED);
    private static final Map<String, String> AI_ACTION_LABELS = Map.of(
            ACTION_CUTTING, "切分 AI 标注",
            ACTION_ELEMENT, "要素 AI 标注",
            ACTION_RELATION, "关系 AI 标注",
            ACTION_STRUCTURED, "结构化 AI 标注");

    private static final String STAGE_ELEMENT = "ELEMENT";
    private static final String STAGE_RELATION = "RELATION";
    private static final String STAGE_DIAGRAM = "DIAGRAM";

    private static final String CONFLICT_ELEMENT = "ELEMENT_MISMATCH";
    private static final String CONFLICT_RELATION_MEMBER = "RELATION_MEMBER_MISMATCH";
    private static final String CONFLICT_RELATION_JUDGMENT = "RELATION_JUDGMENT";
    private static final String CONFLICT_DIAGRAM = "DIAGRAM_MISMATCH";
    private static final String CONFLICT_OTHER = "OTHER";
    private static final Map<String, String> CONFLICT_LABELS = Map.of(
            CONFLICT_ELEMENT, "切分/要素类型不一致",
            CONFLICT_RELATION_MEMBER, "关系涉及要素不一致",
            CONFLICT_RELATION_JUDGMENT, "关系判断失误",
            CONFLICT_DIAGRAM, "图示不一致",
            CONFLICT_OTHER, "其他分歧");

    private static final DateTimeFormatter GENERATED_AT_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final ObjectMapper USAGE_MAPPER = new ObjectMapper();
    private static final String ADOPTION_NOTE =
            "采纳/修改后采纳需存在 APPLIED 且未移除；未应用但内容一致记为巧合一致，不计采纳；草稿与未提交批次不计入最终分母";
    private static final List<String> ADOPTION_ACTION_ORDER = List.of(
            ACTION_CUTTING, ACTION_ELEMENT, ACTION_RELATION);

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final IdentityRule identityRule;
    private final TeachingRepository teachingRepository;
    private final TeachingAdminRepository teachingAdminRepository;
    private final TaskRepository taskRepository;
    private final AnnotationRepository annotationRepository;
    private final AdjudicationRepository adjudicationRepository;
    private final DocumentRepository documentRepository;
    private final AiRepository aiRepository;
    private final IntervalRule intervalRule;
    private final AnnotationPayloadAdapter payloadAdapter;

    public AnalyticsAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            IdentityRule identityRule,
            TeachingRepository teachingRepository,
            TeachingAdminRepository teachingAdminRepository,
            TaskRepository taskRepository,
            AnnotationRepository annotationRepository,
            AdjudicationRepository adjudicationRepository,
            DocumentRepository documentRepository,
            AiRepository aiRepository,
            IntervalRule intervalRule,
            AnnotationPayloadAdapter payloadAdapter) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.identityRule = identityRule;
        this.teachingRepository = teachingRepository;
        this.teachingAdminRepository = teachingAdminRepository;
        this.taskRepository = taskRepository;
        this.annotationRepository = annotationRepository;
        this.adjudicationRepository = adjudicationRepository;
        this.documentRepository = documentRepository;
        this.aiRepository = aiRepository;
        this.intervalRule = intervalRule;
        this.payloadAdapter = payloadAdapter;
    }

    // =====================================================================
    // 1. 教学分析
    // =====================================================================

    @Transactional(readOnly = true)
    public AppResult<TeachingAnalyticsView> teaching(
            String credential, String classId, String studentId, String exerciseId) {
        Auth auth = authenticateTeacher(credential, classId);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        String teacherId = auth.account().accountId();
        String resolvedClassId = blank(classId) ? firstClassId(teacherId) : classId.trim();
        if (blank(resolvedClassId)) {
            return AppResult.fail("请选择班级");
        }
        TeachingClass teachingClass = teachingAdminRepository.findClass(resolvedClassId).orElse(null);
        if (teachingClass == null) {
            return AppResult.fail("班级不存在");
        }
        if (!teacherId.equals(teachingClass.teacherId())) {
            return AppResult.fail("只能查看自己班级的学习情况");
        }

        int threshold = teachingRepository.findWeakThreshold(resolvedClassId).orElse(DEFAULT_THRESHOLD);
        List<ClassMember> rawMembers = safe(teachingAdminRepository.findClassMembers(resolvedClassId));
        LinkedHashMap<String, ClassMember> memberMap = new LinkedHashMap<>();
        for (ClassMember member : rawMembers) {
            if (member != null && !blank(member.studentId())) {
                memberMap.putIfAbsent(member.studentId(), member);
            }
        }
        List<String> allMemberIds = new ArrayList<>(memberMap.keySet());
        String selectedStudentId = blank(studentId) ? "" : studentId.trim();
        List<String> effectiveStudentIds = selectedStudentId.isEmpty()
                ? new ArrayList<>(allMemberIds)
                : (memberMap.containsKey(selectedStudentId) ? List.of(selectedStudentId) : List.of());

        Map<String, Account> accounts = loadAccounts(allMemberIds);
        Map<String, String> pointNames = loadPointNames(teacherId);

        List<Exercise> exercises = safe(teachingRepository.findExercises(
                        resolvedClassId, null, 1, MAX_FETCH).records()).stream()
                .filter(AnalyticsAppService::isPublishedExercise)
                .filter(exercise -> blank(exerciseId) || exerciseId.trim().equals(exercise.exerciseId()))
                .sorted(Comparator
                        .comparing((Exercise exercise) -> exercise.publishedAt() == null
                                ? exercise.createdAt() : exercise.publishedAt(),
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(exercise -> exercise.exerciseId() == null ? "" : exercise.exerciseId()))
                .toList();

        Map<String, Question> questionCache = new LinkedHashMap<>();
        Map<String, List<Question>> exerciseQuestions = new LinkedHashMap<>();
        for (Exercise exercise : exercises) {
            List<Question> loaded = safe(teachingRepository.findExerciseQuestions(exercise.exerciseId()));
            if (loaded.isEmpty() && exercise.questionIds() != null) {
                List<Question> fallback = new ArrayList<>();
                for (String questionId : exercise.questionIds()) {
                    if (blank(questionId)) {
                        continue;
                    }
                    Question question = teachingRepository.findQuestion(questionId).orElse(null);
                    if (question != null) {
                        fallback.add(question);
                    }
                }
                loaded = fallback;
            }
            exerciseQuestions.put(exercise.exerciseId(), loaded);
            for (Question question : loaded) {
                if (question != null && !blank(question.questionId())) {
                    questionCache.putIfAbsent(question.questionId(), question);
                }
            }
        }

        List<LearningMaterial> publishedMaterials = loadPublishedMaterials(resolvedClassId);

        // 收集每名学生的已提交作答与逐题明细；草稿/进行中作答不计入。
        Map<String, StudentData> dataByStudent = new LinkedHashMap<>();
        for (String studentIdValue : allMemberIds) {
            StudentData data = new StudentData(studentIdValue, accountName(studentIdValue, accounts));
            for (Exercise exercise : exercises) {
                List<AnswerRecord> submitted = safe(teachingRepository.findAnswers(
                                studentIdValue, exercise.exerciseId())).stream()
                        .filter(AnalyticsAppService::isSubmittedAnswer)
                        .filter(answer -> answer.exerciseId() == null
                                || exercise.exerciseId().equals(answer.exerciseId()))
                        .sorted(Comparator
                                .comparing(AnswerRecord::submittedAt,
                                        Comparator.nullsFirst(Comparator.naturalOrder()))
                                .thenComparing(answer -> answer.answerId() == null ? "" : answer.answerId()))
                        .toList();
                if (submitted.isEmpty()) {
                    continue;
                }
                data.completedExerciseIds.add(exercise.exerciseId());
                for (AnswerRecord answer : submitted) {
                    TeachingStatus.Status status = TeachingStatus.answer(answer.status());
                    if (TeachingStatus.ANSWER_GRADED.equals(status.code())) {
                        data.graded = true;
                    } else if (TeachingStatus.ANSWER_PENDING_REVIEW.equals(status.code())) {
                        data.pending = true;
                    } else {
                        data.submitted = true;
                    }
                    if (TeachingStatus.ANSWER_GRADED.equals(status.code())) {
                        data.submitted = true;
                    }
                    Double score = TeachingStatus.scoreOrNull(answer.score(), answer.status());
                    if (score != null) {
                        data.bestScoreByExercise.merge(exercise.exerciseId(), clampScore(score), Math::max);
                    }
                    try {
                        Optional<AnswerTiming> timing = teachingRepository.findAnswerTiming(answer.answerId());
                        if (timing != null && timing.isPresent() && timing.get().durationSeconds() > 0) {
                            data.answerDurationSeconds += timing.get().durationSeconds();
                        }
                    } catch (RuntimeException ignored) {
                        // 作答用时缺失不影响学情统计。
                    }
                    List<AnswerItem> items = safe(teachingRepository.findAnswerItems(answer.answerId()));
                    if (items.isEmpty()) {
                        items = fallbackAnswerItems(answer, exerciseQuestions.getOrDefault(
                                exercise.exerciseId(), List.of()));
                    }
                    AnswerInfo info = new AnswerInfo(answer, exercise, items);
                    data.answers.add(info);
                    for (AnswerItem item : items) {
                        if (item == null || blank(item.questionId())) {
                            continue;
                        }
                        data.attemptedQuestions.add(item.questionId());
                        data.questionScores.computeIfAbsent(item.questionId(), key -> new ArrayList<>())
                                .add(clampScore(item.score()));
                    }
                }
            }
            dataByStudent.put(studentIdValue, data);
        }

        // 知识点掌握度：按学生×知识点做连续观测的轻量 BKT 更新（先验 0.5，guess=0.2，slip=0.1，transit=0.15）。
        Map<String, Map<String, BktState>> bktStates = new HashMap<>();
        Map<String, List<TrendPoint>> classSeries = new LinkedHashMap<>();
        for (int exerciseIndex = 0; exerciseIndex < exercises.size(); exerciseIndex++) {
            Exercise exercise = exercises.get(exerciseIndex);
            Set<String> touchedPoints = new LinkedHashSet<>();
            for (String studentIdValue : allMemberIds) {
                StudentData data = dataByStudent.get(studentIdValue);
                if (data == null) {
                    continue;
                }
                Map<String, List<Double>> scoresByPoint = new LinkedHashMap<>();
                for (AnswerInfo info : data.answers) {
                    if (!exercise.exerciseId().equals(info.exercise().exerciseId())) {
                        continue;
                    }
                    for (AnswerItem item : info.items()) {
                        if (item == null) {
                            continue;
                        }
                        Question question = resolveQuestion(item, questionCache);
                        if (question == null || question.pointIds() == null) {
                            continue;
                        }
                        double score = clampScore(item.score());
                        for (String pointId : distinctNonBlank(question.pointIds())) {
                            scoresByPoint.computeIfAbsent(pointId, key -> new ArrayList<>()).add(score);
                        }
                    }
                }
                for (Map.Entry<String, List<Double>> entry : scoresByPoint.entrySet()) {
                    BktState state = bktStates.computeIfAbsent(studentIdValue, key -> new HashMap<>())
                            .computeIfAbsent(entry.getKey(), key -> new BktState());
                    for (double score : entry.getValue()) {
                        state.observe(score);
                    }
                    touchedPoints.add(entry.getKey());
                }
            }
            for (String pointId : touchedPoints) {
                double sum = 0.0;
                int count = 0;
                for (String studentIdValue : allMemberIds) {
                    BktState state = bktStates.getOrDefault(studentIdValue, Map.of()).get(pointId);
                    if (state != null && state.attempts > 0) {
                        sum += state.p * 100.0;
                        count++;
                    }
                }
                if (count > 0) {
                    classSeries.computeIfAbsent(pointId, key -> new ArrayList<>())
                            .add(new TrendPoint(exerciseLabel(exercise, exerciseIndex), round1(sum / count)));
                }
            }
        }

        Map<String, Map<String, Double>> studentMastery = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> studentAttempts = new LinkedHashMap<>();
        for (String studentIdValue : allMemberIds) {
            Map<String, Double> masteryMap = new LinkedHashMap<>();
            Map<String, Integer> attemptsMap = new LinkedHashMap<>();
            for (Map.Entry<String, BktState> entry
                    : bktStates.getOrDefault(studentIdValue, Map.of()).entrySet()) {
                if (entry.getValue().attempts > 0) {
                    masteryMap.put(entry.getKey(), round1(entry.getValue().p * 100.0));
                    attemptsMap.put(entry.getKey(), entry.getValue().attempts);
                }
            }
            studentMastery.put(studentIdValue, masteryMap);
            studentAttempts.put(studentIdValue, attemptsMap);
        }

        // 只展示有作答记录的知识点，顺序优先按教师知识点列表。
        List<String> orderedPointIds = new ArrayList<>();
        for (String pointId : pointNames.keySet()) {
            if (classSeries.containsKey(pointId) && !orderedPointIds.contains(pointId)) {
                orderedPointIds.add(pointId);
            }
        }
        classSeries.keySet().stream().filter(id -> !orderedPointIds.contains(id)).sorted()
                .forEach(orderedPointIds::add);

        Map<String, Double> classMastery = new LinkedHashMap<>();
        Map<String, Integer> classAttempts = new LinkedHashMap<>();
        Map<String, Integer> classWeakStudents = new LinkedHashMap<>();
        List<KnowledgePointStat> byKnowledgePoint = new ArrayList<>();
        List<KnowledgeTrend> trends = new ArrayList<>();
        List<PointRef> heatmapPoints = new ArrayList<>();
        for (String pointId : orderedPointIds) {
            double sumMastery = 0.0;
            int studentCount = 0;
            int attempts = 0;
            int weakStudents = 0;
            for (String studentIdValue : allMemberIds) {
                BktState state = bktStates.getOrDefault(studentIdValue, Map.of()).get(pointId);
                if (state == null || state.attempts <= 0) {
                    continue;
                }
                double mastery = state.p * 100.0;
                sumMastery += mastery;
                studentCount++;
                attempts += state.attempts;
                if (mastery < threshold) {
                    weakStudents++;
                }
            }
            double mastery = studentCount == 0 ? 0.0 : round1(sumMastery / studentCount);
            classMastery.put(pointId, mastery);
            classAttempts.put(pointId, attempts);
            classWeakStudents.put(pointId, weakStudents);
            String pointName = resolvePointName(pointId, pointNames);
            List<TrendPoint> series = safe(classSeries.get(pointId));
            double slope = regressionSlope(series.stream().map(TrendPoint::mastery).toList());
            String trend;
            double trendDelta;
            if (series.size() < 2) {
                trend = "insufficient";
                trendDelta = 0.0;
            } else {
                trendDelta = round1(slope);
                if (slope > TREND_SLOPE_THRESHOLD) {
                    trend = "up";
                } else if (slope < -TREND_SLOPE_THRESHOLD) {
                    trend = "down";
                } else {
                    trend = "stable";
                }
            }
            byKnowledgePoint.add(new KnowledgePointStat(
                    pointId, pointName, mastery, attempts, weakStudents, trend, trendDelta));
            trends.add(new KnowledgeTrend(pointId, pointName, List.copyOf(series)));
            heatmapPoints.add(new PointRef(pointId, pointName));
        }

        // 题型聚合与错误分布（仅统计当前筛选范围内的学生）。
        Map<String, double[]> typeAgg = new LinkedHashMap<>();
        Map<String, Integer> errorCounts = new LinkedHashMap<>();
        for (String studentIdValue : effectiveStudentIds) {
            StudentData data = dataByStudent.get(studentIdValue);
            if (data == null) {
                continue;
            }
            for (AnswerInfo info : data.answers) {
                for (AnswerItem item : info.items()) {
                    if (item == null) {
                        continue;
                    }
                    Question question = resolveQuestion(item, questionCache);
                    String type = normalizeQuestionType(question == null ? null : question.type());
                    double[] agg = typeAgg.computeIfAbsent(type, key -> new double[2]);
                    agg[0] += 1.0;
                    agg[1] += clampScore(item.score());
                    for (DifferenceItem difference : safe(item.differences())) {
                        errorCounts.merge(classifyError(difference), 1, Integer::sum);
                    }
                }
            }
        }
        List<QuestionTypeStat> byQuestionType = new ArrayList<>();
        for (String type : QUESTION_TYPE_ORDER) {
            double[] agg = typeAgg.get(type);
            if (agg == null || agg[0] <= 0) {
                continue;
            }
            double average = round1(agg[1] / agg[0]);
            byQuestionType.add(new QuestionTypeStat(type, type, (int) agg[0], average, average));
        }
        List<ErrorTypeCount> errorDistribution = errorCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> new ErrorTypeCount(entry.getKey(), entry.getValue()))
                .toList();

        // 学生列表、薄弱知识点与掌握度热力图。
        List<StudentAnalytics> students = new ArrayList<>();
        List<HeatmapStudent> heatmapStudents = new ArrayList<>();
        Map<String, Double> studentAverageScores = new LinkedHashMap<>();
        int weakStudentCount = 0;
        List<Double> allBestScores = new ArrayList<>();
        int submittedPairCount = 0;
        for (String studentIdValue : allMemberIds) {
            StudentData data = dataByStudent.get(studentIdValue);
            if (data == null) {
                continue;
            }
            Double averageScore = data.bestScoreByExercise.isEmpty() ? null
                    : round1(mean(data.bestScoreByExercise.values()));
            studentAverageScores.put(studentIdValue, averageScore);
        }
        for (String studentIdValue : effectiveStudentIds) {
            StudentData data = dataByStudent.get(studentIdValue);
            if (data == null) {
                continue;
            }
            submittedPairCount += data.completedExerciseIds.size();
            allBestScores.addAll(data.bestScoreByExercise.values());
            Double averageScore = studentAverageScores.get(studentIdValue);
            List<PointMasteryRef> weak = weakPoints(studentMastery.getOrDefault(studentIdValue, Map.of()),
                    pointNames, threshold);
            if (!weak.isEmpty()) {
                weakStudentCount++;
            }
            String name = data.name;
            int materialsCompleted = 0;
            long materialDurationSeconds = 0L;
            for (LearningMaterial material : publishedMaterials) {
                try {
                    Optional<LearningRecord> record = teachingRepository.findLearningRecord(
                            studentIdValue, material.materialId());
                    if (record != null && record.isPresent()) {
                        materialsCompleted++;
                        materialDurationSeconds += Math.max(0L, record.get().durationSeconds());
                    }
                } catch (RuntimeException ignored) {
                    // 单条材料学习记录异常不影响统计。
                }
            }
            long answerDurationSeconds = Math.max(0L, data.answerDurationSeconds);
            students.add(new StudentAnalytics(
                    studentIdValue,
                    name,
                    averageScore,
                    completionLabel(data),
                    weak.stream().map(PointMasteryRef::pointId).toList(),
                    weak.stream().map(PointMasteryRef::pointName).toList(),
                    answerDurationSeconds,
                    materialDurationSeconds,
                    answerDurationSeconds + materialDurationSeconds,
                    materialsCompleted,
                    publishedMaterials.size()));

            List<HeatmapCell> cells = new ArrayList<>();
            for (String pointId : orderedPointIds) {
                Integer attempts = studentAttempts.getOrDefault(studentIdValue, Map.of()).get(pointId);
                Double mastery = studentMastery.getOrDefault(studentIdValue, Map.of()).get(pointId);
                if (attempts != null && attempts > 0 && mastery != null) {
                    cells.add(new HeatmapCell(pointId, mastery, attempts));
                }
            }
            heatmapStudents.add(new HeatmapStudent(studentIdValue, name, List.copyOf(cells)));
        }

        int studentCount = effectiveStudentIds.size();
        int exerciseCount = exercises.size();
        double completionRate = studentCount == 0 || exerciseCount == 0 ? 0.0
                : round1(submittedPairCount * 100.0 / (studentCount * exerciseCount));
        Double overallAverageScore = allBestScores.isEmpty() ? null : round1(mean(allBestScores));
        int weakPointCount = (int) classMastery.values().stream()
                .filter(value -> value != null && value < threshold).count();
        TeachingOverview overview = new TeachingOverview(
                studentCount, exerciseCount, submittedPairCount, completionRate,
                overallAverageScore, weakPointCount, weakStudentCount);

        List<Question> pool = loadQuestionPool(resolvedClassId, questionCache);
        List<Recommendation> recommendations = buildRecommendations(
                allMemberIds, dataByStudent, selectedStudentId, studentAverageScores,
                studentMastery, classMastery, pointNames, questionCache, pool, threshold);

        return AppResult.ok(new TeachingAnalyticsView(
                teachingClass.classId(),
                teachingClass.name() == null ? "" : teachingClass.name(),
                threshold,
                selectedStudentId,
                overview,
                List.copyOf(byQuestionType),
                List.copyOf(byKnowledgePoint),
                new Heatmap(List.copyOf(heatmapPoints), List.copyOf(heatmapStudents)),
                List.copyOf(trends),
                List.copyOf(students),
                List.copyOf(recommendations),
                List.copyOf(errorDistribution)));
    }

    private List<PointMasteryRef> weakPoints(
            Map<String, Double> mastery, Map<String, String> pointNames, int threshold) {
        List<PointMasteryRef> weak = new ArrayList<>();
        for (Map.Entry<String, Double> entry : mastery.entrySet()) {
            if (entry.getValue() != null && entry.getValue() < threshold) {
                weak.add(new PointMasteryRef(entry.getKey(),
                        resolvePointName(entry.getKey(), pointNames), entry.getValue()));
            }
        }
        weak.sort(Comparator.comparingDouble(PointMasteryRef::mastery)
                .thenComparing(PointMasteryRef::pointName)
                .thenComparing(PointMasteryRef::pointId));
        return weak;
    }

    private List<Recommendation> buildRecommendations(
            List<String> allMemberIds,
            Map<String, StudentData> dataByStudent,
            String targetStudentId,
            Map<String, Double> studentAverageScores,
            Map<String, Map<String, Double>> studentMastery,
            Map<String, Double> classMastery,
            Map<String, String> pointNames,
            Map<String, Question> questionCache,
            List<Question> pool,
            int threshold) {
        if (pool.isEmpty()) {
            return List.of();
        }
        boolean studentMode = !blank(targetStudentId);
        StudentData targetData = studentMode ? dataByStudent.get(targetStudentId) : null;

        // 题目级统计：作答次数、平均分、每题学生平均分。
        Map<String, QuestionStat> questionStats = new HashMap<>();
        for (StudentData data : dataByStudent.values()) {
            for (Map.Entry<String, List<Double>> entry : data.questionScores.entrySet()) {
                if (entry.getValue() == null || entry.getValue().isEmpty()) {
                    continue;
                }
                QuestionStat stat = questionStats.computeIfAbsent(entry.getKey(), key -> new QuestionStat());
                double average = mean(entry.getValue());
                stat.studentAverages.put(data.studentId, average);
                stat.scoreSum += entry.getValue().stream().mapToDouble(Double::doubleValue).sum();
                stat.scoreCount += entry.getValue().size();
            }
        }

        // 学生相似度协同过滤：学生×题目平均得分向量余弦相似度；数据不足时自动回退。
        List<Peer> peers = new ArrayList<>();
        boolean cfAvailable = false;
        if (studentMode && targetData != null && targetData.attemptedQuestions.size() >= 2) {
            Map<String, Double> targetVector = averageQuestionScores(targetData);
            for (String otherId : allMemberIds) {
                if (otherId.equals(targetStudentId)) {
                    continue;
                }
                StudentData other = dataByStudent.get(otherId);
                if (other == null || other.attemptedQuestions.size() < 2) {
                    continue;
                }
                long common = targetData.attemptedQuestions.stream()
                        .filter(other.attemptedQuestions::contains).count();
                if (common < 2) {
                    continue;
                }
                double similarity = cosineSimilarity(targetVector, averageQuestionScores(other));
                if (similarity > 0.15) {
                    peers.add(new Peer(otherId, similarity));
                }
            }
            peers.sort(Comparator.comparingDouble(Peer::similarity).reversed()
                    .thenComparing(Peer::studentId));
            if (peers.size() > 3) {
                peers = new ArrayList<>(peers.subList(0, 3));
            }
            cfAvailable = !peers.isEmpty();
        }

        double targetAbility;
        if (studentMode) {
            Double average = studentAverageScores.get(targetStudentId);
            if (average != null) {
                targetAbility = clamp01(average / 100.0);
            } else {
                Map<String, Double> mastery = studentMastery.getOrDefault(targetStudentId, Map.of());
                targetAbility = mastery.isEmpty() ? 0.5 : clamp01(mean(mastery.values()) / 100.0);
            }
        } else {
            targetAbility = classMastery.isEmpty() ? 0.5 : clamp01(mean(classMastery.values()) / 100.0);
        }

        List<ScoredRecommendation> candidates = new ArrayList<>();
        for (Question question : pool) {
            if (question == null || blank(question.questionId())) {
                continue;
            }
            String questionId = question.questionId();
            QuestionStat stat = questionStats.get(questionId);
            List<String> pointIds = distinctNonBlank(question.pointIds());

            // 题目的掌握度取值：有个人掌握度用个人，否则回退班级平均，仍无则中性 50。
            List<Double> resolvedMasteries = new ArrayList<>();
            double weakestMastery = Double.MAX_VALUE;
            String weakestPointId = null;
            boolean weakestPersonal = false;
            for (String pointId : pointIds) {
                Double personal = studentMode
                        ? studentMastery.getOrDefault(targetStudentId, Map.of()).get(pointId) : null;
                Double value = personal != null ? personal : classMastery.get(pointId);
                double mastery = value == null ? 50.0 : value;
                resolvedMasteries.add(mastery);
                if (mastery < weakestMastery) {
                    weakestMastery = mastery;
                    weakestPointId = pointId;
                    weakestPersonal = personal != null;
                }
            }
            double averageMastery = resolvedMasteries.isEmpty() ? 50.0 : mean(resolvedMasteries);
            double contentWeakness = clamp01(1.0 - averageMastery / 100.0);

            boolean isWeakPoint = false;
            for (String pointId : pointIds) {
                Double personal = studentMode
                        ? studentMastery.getOrDefault(targetStudentId, Map.of()).get(pointId) : null;
                double value = personal != null ? personal
                        : classMastery.getOrDefault(pointId, 50.0);
                if (value < threshold) {
                    isWeakPoint = true;
                    break;
                }
            }

            Double targetQuestionScore = null;
            boolean attempted;
            if (studentMode) {
                if (targetData != null) {
                    List<Double> scores = targetData.questionScores.get(questionId);
                    if (scores != null && !scores.isEmpty()) {
                        targetQuestionScore = mean(scores);
                    }
                }
                attempted = targetQuestionScore != null;
            } else {
                targetQuestionScore = stat == null ? null : stat.averageScore();
                attempted = stat != null && stat.scoreCount > 0;
            }
            int attemptCount = stat == null ? 0 : stat.scoreCount;
            double scarcity = 1.0 - Math.min(1.0, attemptCount / 3.0);
            double difficultyLevel = difficultyLevel(question.difficulty());
            double risk = 0.55 * contentWeakness + 0.25 * scarcity + 0.20 * difficultyLevel;
            boolean lowScore = attempted && targetQuestionScore != null && targetQuestionScore < threshold;
            if (lowScore) {
                risk = Math.min(1.2, risk + 0.15);
            }

            double peerSignal = 0.0;
            if (cfAvailable) {
                double weighted = 0.0;
                double weightTotal = 0.0;
                for (Peer peer : peers) {
                    Double signal = stat == null ? null : stat.studentAverages.get(peer.studentId);
                    if (signal == null && !pointIds.isEmpty()) {
                        double sum = 0.0;
                        int count = 0;
                        for (String pointId : pointIds) {
                            Double mastery = studentMastery.getOrDefault(peer.studentId, Map.of()).get(pointId);
                            if (mastery != null) {
                                sum += mastery;
                                count++;
                            }
                        }
                        if (count > 0) {
                            signal = sum / count;
                        }
                    }
                    if (signal != null) {
                        weighted += peer.similarity * clamp01(signal / 100.0);
                        weightTotal += peer.similarity;
                    }
                }
                peerSignal = weightTotal <= 0 ? 0.0 : clamp01(weighted / weightTotal);
            }

            double desiredDifficulty = Math.max(0.25, Math.min(0.85, targetAbility));
            double difficultyFit = 1.0 - Math.abs(difficultyLevel - desiredDifficulty);
            boolean unanswered = !attempted;

            List<String> reasonCodes = new ArrayList<>();
            List<String> reasonParts = new ArrayList<>();
            if (isWeakPoint) {
                reasonCodes.add("weak_point");
                String pointName = resolvePointName(weakestPointId, pointNames);
                if (studentMode && weakestPersonal) {
                    reasonParts.add("你在「" + pointName + "」掌握度偏低（"
                            + formatPercent(weakestMastery) + "%）");
                } else if (studentMode) {
                    reasonParts.add("班级在「" + pointName + "」掌握度偏低（"
                            + formatPercent(weakestMastery) + "%），你尚未练习该知识点");
                } else {
                    reasonParts.add("班级在「" + pointName + "」掌握度偏低（"
                            + formatPercent(weakestMastery) + "%）");
                }
            }
            if (lowScore) {
                reasonCodes.add("low_score");
                if (studentMode) {
                    reasonParts.add("你此前在该题得分偏低（" + formatPercent(targetQuestionScore) + "%）");
                } else {
                    reasonParts.add("班级在该题平均得分偏低（" + formatPercent(targetQuestionScore) + "%）");
                }
            }
            if (cfAvailable && peerSignal >= 0.45) {
                reasonCodes.add("similar_peers");
                reasonParts.add("相似同学在该题相关知识点表现较好");
            }
            if (unanswered) {
                reasonCodes.add("unanswered");
                reasonParts.add(studentMode ? "该题尚未练习" : "该题班级尚未练习");
            }
            if (difficultyFit >= 0.55) {
                reasonCodes.add("difficulty_fit");
                if (reasonParts.size() < 3) {
                    reasonParts.add("题目难度与当前水平较匹配");
                }
            }
            if (reasonCodes.isEmpty()) {
                reasonCodes.add("difficulty_fit");
                reasonParts.add("结合知识点掌握度与题目难度推荐练习");
            }

            double score = 0.30 * contentWeakness
                    + 0.20 * clamp01(risk)
                    + 0.12 * (unanswered ? 1.0 : 0.15)
                    + 0.18 * (cfAvailable ? peerSignal : 0.0)
                    + 0.10 * difficultyFit
                    + 0.10 * (isWeakPoint ? 1.0 : 0.0);
            if (lowScore) {
                score += 0.08;
            }
            boolean masteredHigh = attempted && targetQuestionScore != null && targetQuestionScore >= 80.0;
            if (masteredHigh) {
                score *= 0.30;
            } else if (averageMastery >= 85.0) {
                score *= 0.55;
            }

            Double masteryOutput = pointIds.isEmpty() ? null : round1(resolvedMasteries.get(0));
            List<String> pointNamesOut = pointIds.stream()
                    .map(pointId -> resolvePointName(pointId, pointNames)).toList();
            String reason = reasonParts.isEmpty() ? "结合知识点掌握度与题目难度推荐练习"
                    : String.join("，", reasonParts) + "。";
            Recommendation recommendation = new Recommendation(
                    questionId,
                    question.stem() == null ? "" : question.stem(),
                    normalizeQuestionType(question.type()),
                    question.difficulty(),
                    pointIds,
                    pointNamesOut,
                    reason,
                    reasonCodes,
                    masteryOutput);
            candidates.add(new ScoredRecommendation(score, recommendation, pointIds));
        }

        // 贪心选 6~8 条：同知识点重复推荐施加多样性惩罚。
        int limit = Math.min(8, candidates.size());
        List<Recommendation> selected = new ArrayList<>();
        Map<String, Integer> selectedByPoint = new HashMap<>();
        List<ScoredRecommendation> remaining = new ArrayList<>(candidates);
        while (selected.size() < limit && !remaining.isEmpty()) {
            ScoredRecommendation best = null;
            double bestAdjusted = Double.NEGATIVE_INFINITY;
            for (ScoredRecommendation candidate : remaining) {
                double adjusted = candidate.score;
                for (String pointId : candidate.pointIds) {
                    adjusted -= 0.08 * selectedByPoint.getOrDefault(pointId, 0);
                }
                if (best == null || adjusted > bestAdjusted
                        || (adjusted == bestAdjusted && candidate.view.questionId()
                        .compareTo(best.view.questionId()) < 0)) {
                    best = candidate;
                    bestAdjusted = adjusted;
                }
            }
            if (best == null) {
                break;
            }
            remaining.remove(best);
            selected.add(best.view);
            for (String pointId : best.pointIds) {
                selectedByPoint.merge(pointId, 1, Integer::sum);
            }
        }
        return selected;
    }

    private List<LearningMaterial> loadPublishedMaterials(String classId) {
        try {
            var result = teachingRepository.findMaterials(classId, "PUBLISHED", 1, MAX_FETCH);
            if (result == null) {
                return List.of();
            }
            return safe(result.records()).stream()
                    .filter(material -> material != null && !blank(material.materialId()))
                    .filter(material -> material.status() == null
                            || "PUBLISHED".equalsIgnoreCase(material.status().trim())
                            || material.status().contains("已发布"))
                    .toList();
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private List<Question> loadQuestionPool(String classId, Map<String, Question> exerciseQuestionCache) {
        List<Question> loaded = safe(teachingRepository.findQuestions(classId, null, 1, MAX_FETCH).records())
                .stream()
                .filter(question -> question != null && !blank(question.questionId()))
                .filter(question -> !"REMOVED".equalsIgnoreCase(question.status())
                        && !"DELETED".equalsIgnoreCase(question.status()))
                .collect(Collectors.toMap(Question::questionId, Function.identity(),
                        (left, right) -> left, LinkedHashMap::new))
                .values().stream()
                .sorted(Comparator.comparing(Question::questionId))
                .collect(Collectors.toList());
        if (!loaded.isEmpty()) {
            return loaded;
        }
        return exerciseQuestionCache.values().stream()
                .filter(question -> question != null && !blank(question.questionId()))
                .filter(question -> !"REMOVED".equalsIgnoreCase(question.status())
                        && !"DELETED".equalsIgnoreCase(question.status()))
                .collect(Collectors.toMap(Question::questionId, Function.identity(),
                        (left, right) -> left, LinkedHashMap::new))
                .values().stream()
                .sorted(Comparator.comparing(Question::questionId))
                .collect(Collectors.toList());
    }

    private Question resolveQuestion(String questionId, Map<String, Question> cache) {
        if (blank(questionId)) {
            return null;
        }
        if (cache.containsKey(questionId)) {
            return cache.get(questionId);
        }
        Question loaded = teachingRepository.findQuestion(questionId).orElse(null);
        cache.put(questionId, loaded);
        return loaded;
    }

    /** 优先按作答时的题目版本解析题型/知识点，版本与当前一致时不额外查询。 */
    private Question resolveQuestion(AnswerItem item, Map<String, Question> cache) {
        if (item == null) {
            return null;
        }
        String questionId = item.questionId();
        if (blank(questionId)) {
            return null;
        }
        Question base = resolveQuestion(questionId, cache);
        int version = item.questionVersion();
        if (version <= 0 || (base != null && base.version() == version)) {
            return base;
        }
        String versionKey = questionId + "#" + version;
        if (cache.containsKey(versionKey)) {
            return cache.get(versionKey);
        }
        Question versioned = teachingRepository.findQuestionVersion(questionId, version).orElse(base);
        cache.put(versionKey, versioned);
        return versioned;
    }

    private Map<String, String> loadPointNames(String teacherId) {
        Map<String, String> names = new LinkedHashMap<>();
        for (KnowledgePoint point : safe(teachingRepository.findKnowledgePoints(
                teacherId, null, 1, MAX_FETCH).records())) {
            if (point != null && !blank(point.pointId())) {
                names.putIfAbsent(point.pointId(), point.name() == null ? point.pointId() : point.name());
            }
        }
        return names;
    }

    private String resolvePointName(String pointId, Map<String, String> pointNames) {
        if (blank(pointId)) {
            return "未知知识点";
        }
        String cached = pointNames.get(pointId);
        if (cached != null) {
            return cached;
        }
        Optional<KnowledgePoint> found = teachingRepository.findKnowledgePoint(pointId);
        String loaded = found == null ? "未知知识点" : found
                .map(KnowledgePoint::name)
                .filter(name -> name != null && !name.isBlank())
                .orElse("未知知识点");
        pointNames.put(pointId, loaded);
        return loaded;
    }

    private List<AnswerItem> fallbackAnswerItems(AnswerRecord answer, List<Question> questions) {
        List<AnswerItem> items = new ArrayList<>();
        if (questions != null && !questions.isEmpty()) {
            for (Question question : questions) {
                if (question == null || blank(question.questionId())) {
                    continue;
                }
                items.add(new AnswerItem(null, answer.answerId(), question.questionId(),
                        null, clampScore(answer.score()), List.of(), question.version()));
            }
            return items;
        }
        if (!blank(answer.questionId())) {
            items.add(new AnswerItem(null, answer.answerId(), answer.questionId(),
                    answer.answer(), clampScore(answer.score()), List.of(), 0));
        }
        return items;
    }

    private static String completionLabel(StudentData data) {
        if (data.graded) {
            return "已批改";
        }
        if (data.pending) {
            return "待批改";
        }
        if (data.submitted) {
            return "已提交";
        }
        return "未开始";
    }

    private static String exerciseLabel(Exercise exercise, int index) {
        if (exercise != null && exercise.name() != null && !exercise.name().isBlank()) {
            return exercise.name();
        }
        return "练习" + (index + 1);
    }

    private static boolean isPublishedExercise(Exercise exercise) {
        if (exercise == null) {
            return false;
        }
        String status = exercise.status() == null ? "" : exercise.status().trim();
        return EXERCISE_PUBLISHED.equalsIgnoreCase(status) || status.contains(EXERCISE_PUBLISHED_CN);
    }

    private static boolean isSubmittedAnswer(AnswerRecord answer) {
        if (answer == null || answer.status() == null || answer.status().isBlank()) {
            return false;
        }
        String status = answer.status().trim().toUpperCase(Locale.ROOT);
        if (status.contains("草稿") || status.contains("DRAFT") || status.contains("IN_PROGRESS")
                || status.contains("进行中") || status.contains("学习中")) {
            return false;
        }
        return true;
    }

    private static String normalizeQuestionType(String rawType) {
        String value = rawType == null ? "" : rawType.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        if (value.contains("单选") || lower.contains("single")) {
            return "单选";
        }
        if (value.contains("多选") || lower.contains("multiple") || lower.equals("multi")
                || lower.startsWith("multi_")) {
            return "多选";
        }
        if (value.contains("判断") || lower.contains("judg") || lower.contains("true_false")
                || lower.contains("truefalse")) {
            return "判断";
        }
        if (value.contains("切分") || value.contains("切割") || lower.contains("cut")
                || lower.contains("segment")) {
            return "切分";
        }
        if (value.contains("要素") || lower.contains("element")) {
            return "要素";
        }
        if (value.contains("关系") || lower.contains("relation")) {
            return "关系";
        }
        if (value.contains("综合") || lower.contains("composite")) {
            return "综合标注";
        }
        return "其他";
    }

    private static String classifyError(DifferenceItem difference) {
        if (difference == null) {
            return "其他";
        }
        String text = (difference.type() == null ? "" : difference.type()) + " "
                + (difference.object() == null ? "" : difference.object()) + " "
                + (difference.note() == null ? "" : difference.note());
        if (text.contains("切分") || text.contains("切割")) {
            return "切分";
        }
        if (text.contains("要素")) {
            return "要素";
        }
        if (text.contains("关系")) {
            return "关系";
        }
        if (text.contains("图示")) {
            return "图示";
        }
        return "其他";
    }

    private static double difficultyLevel(String difficulty) {
        String value = difficulty == null ? "" : difficulty.trim().toLowerCase(Locale.ROOT);
        if (value.contains("易") || value.equals("easy") || value.equals("simple")) {
            return 0.35;
        }
        if (value.contains("难") || value.equals("hard") || value.equals("difficult")) {
            return 0.85;
        }
        return 0.60;
    }

    private static Map<String, Double> averageQuestionScores(StudentData data) {
        Map<String, Double> result = new HashMap<>();
        for (Map.Entry<String, List<Double>> entry : data.questionScores.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                result.put(entry.getKey(), mean(entry.getValue()));
            }
        }
        return result;
    }

    private static double cosineSimilarity(Map<String, Double> left, Map<String, Double> right) {
        Set<String> keys = new HashSet<>(left.keySet());
        keys.addAll(right.keySet());
        double dot = 0.0;
        double leftNorm = 0.0;
        double rightNorm = 0.0;
        for (String key : keys) {
            double l = left.getOrDefault(key, 0.0);
            double r = right.getOrDefault(key, 0.0);
            dot += l * r;
            leftNorm += l * l;
            rightNorm += r * r;
        }
        if (leftNorm <= 0.0 || rightNorm <= 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }

    private static double regressionSlope(List<Double> values) {
        int n = values == null ? 0 : values.size();
        if (n < 2) {
            return 0.0;
        }
        double sumX = 0.0;
        double sumY = 0.0;
        double sumXY = 0.0;
        double sumXX = 0.0;
        for (int index = 0; index < n; index++) {
            double y = values.get(index) == null ? 0.0 : values.get(index);
            sumX += index;
            sumY += y;
            sumXY += index * y;
            sumXX += (double) index * index;
        }
        double denominator = n * sumXX - sumX * sumX;
        if (denominator == 0.0) {
            return 0.0;
        }
        return (n * sumXY - sumX * sumY) / denominator;
    }

    private static String formatPercent(double value) {
        double rounded = round1(value);
        if (Math.abs(rounded - Math.rint(rounded)) < 0.001) {
            return String.valueOf((int) Math.round(rounded));
        }
        return String.format(Locale.ROOT, "%.1f", rounded);
    }

    // =====================================================================
    // 2. 标注质量分析
    // =====================================================================

    @Transactional
    public AppResult<AnnotationAnalyticsView> annotation(String credential, String taskId) {
        Auth auth = authenticateAnyRole(credential,
                Set.of(IdentityType.ARBITER, IdentityType.TASK_MANAGER, IdentityType.ADMIN),
                "无权查看标注质量分析");
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        IdentityType identity = auth.user().identity();
        String accountId = auth.account().accountId();
        List<AnnotationTask> allTasks = safe(taskRepository.findAll(null, 1, MAX_FETCH).records());
        List<AnnotationTask> scopedTasks;
        if (!blank(taskId)) {
            String requestedTaskId = taskId.trim();
            AnnotationTask task = allTasks.stream()
                    .filter(candidate -> candidate != null && requestedTaskId.equals(candidate.taskId()))
                    .findFirst()
                    .orElseGet(() -> taskRepository.findById(requestedTaskId).orElse(null));
            if (task == null) {
                return AppResult.fail("任务不存在");
            }
            if (isExcludedTask(task)) {
                return AppResult.fail("任务不存在或已撤回");
            }
            if (identity == IdentityType.ARBITER && !isOwnArbiterTask(task, accountId)) {
                return AppResult.fail("只能查看自己参与仲裁的任务");
            }
            scopedTasks = List.of(task);
        } else {
            scopedTasks = allTasks.stream()
                    .filter(Objects::nonNull)
                    .filter(task -> !isExcludedTask(task))
                    .filter(task -> identity != IdentityType.ARBITER || isOwnArbiterTask(task, accountId))
                    .toList();
        }

        Set<String> taskIds = scopedTasks.stream()
                .map(AnnotationTask::taskId).filter(id -> !blank(id))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, Document> documents = new LinkedHashMap<>();
        Map<String, String> documentTexts = new HashMap<>();
        for (AnnotationTask task : scopedTasks) {
            for (String documentId : taskDocumentIds(task)) {
                if (!documents.containsKey(documentId)) {
                    Document document = documentRepository.findById(documentId).orElse(null);
                    documents.put(documentId, document);
                    documentTexts.put(documentId, document == null ? "" : documentText(document));
                }
            }
        }

        // 收集范围内所有有效提交（去重）。
        Map<String, SubmissionRecord> submissionMap = new LinkedHashMap<>();
        List<RoundContext> roundContexts = new ArrayList<>();
        for (AnnotationTask task : scopedTasks) {
            for (String documentId : taskDocumentIds(task)) {
                String docText = documentTexts.getOrDefault(documentId, "");
                String docTitle = documentTitle(documentId, documents.get(documentId));
                for (TaskRound round : safe(taskRepository.findRounds(task.taskId(), documentId))) {
                    if (round == null || blank(round.roundId())) {
                        continue;
                    }
                    roundContexts.add(new RoundContext(task, documentId, round));
                    for (Submission submission : safe(annotationRepository.findSubmissionsByRound(
                            round.roundId(), null))) {
                        if (!RoundPolicy.active(submission)) {
                            continue;
                        }
                        if (!blank(submission.roundId()) && !round.roundId().equals(submission.roundId())) {
                            continue;
                        }
                        String key = submissionKey(submission, round, documentId);
                        if (key == null || submissionMap.containsKey(key)) {
                            continue;
                        }
                        submissionMap.putIfAbsent(key, new SubmissionRecord(
                                task, round, submission, parseContent(submission.content()),
                                documentId, docTitle, docText));
                    }
                }
            }
        }
        List<SubmissionRecord> records = new ArrayList<>(submissionMap.values());
        DiagramLookup diagramLookup = loadSavedDiagrams(roundContexts, records);
        Map<String, List<AdjudicationRecord>> roundDecisions = new LinkedHashMap<>();
        List<AdjudicationRecord> scopedDecisions = new ArrayList<>();
        for (RoundContext context : roundContexts) {
            if (context == null || context.round() == null
                    || blank(context.round().roundId())
                    || roundDecisions.containsKey(context.round().roundId())) {
                continue;
            }
            List<AdjudicationRecord> decisions = safe(
                    adjudicationRepository.findDecisionsByRound(context.round().roundId()));
            if (decisions.isEmpty() && context.task() != null
                    && context.round().type() != null) {
                try {
                    decisions = safe(adjudicationRepository.findDecisions(
                            context.task().taskId(), context.documentId(),
                            context.round().type()));
                } catch (RuntimeException ignored) {
                    decisions = List.of();
                }
            }
            roundDecisions.put(context.round().roundId(), decisions);
            for (AdjudicationRecord decision : decisions) {
                if (decision != null) {
                    scopedDecisions.add(decision);
                }
            }
        }
        Map<SubmissionRecord, AnnotationContent> effectiveDiagramContents = new IdentityHashMap<>();
        for (SubmissionRecord record : records) {
            Diagram saved = diagramLookup.diagramFor(record.round().roundId(),
                    record.submission().annotatorId());
            effectiveDiagramContents.put(record, saved == null
                    ? record.content() : withSavedDiagram(record.content(), saved));
        }

        // AI 标注使用统计（仅统计本范围内任务会话）。
        List<AiRepository.AiActionUsage> allAiUsage = safe(aiRepository.findAnnotationActionUsage());
        List<AiRepository.AiActionUsage> scopedAiUsage = allAiUsage.stream()
                .filter(usage -> usage != null && usage.count() > 0 && !blank(usage.action()))
                .filter(usage -> ANNOTATION_AI_ACTIONS.contains(
                        usage.action().trim().toUpperCase(Locale.ROOT)))
                .filter(usage -> !blank(usage.scopeId()) && taskIds.contains(usage.scopeId()))
                .filter(usage -> blank(usage.scopeType())
                        || "TASK".equalsIgnoreCase(usage.scopeType().trim()))
                .toList();
        int totalAiActions = scopedAiUsage.stream().mapToInt(usage -> (int) usage.count()).sum();

        // 收集所有需要的账号姓名。
        Set<String> accountIds = new LinkedHashSet<>();
        for (AnnotationTask task : scopedTasks) {
            if (task.annotatorIds() != null) {
                for (String annotatorId : task.annotatorIds()) {
                    if (!blank(annotatorId)) {
                        accountIds.add(annotatorId);
                    }
                }
            }
        }
        for (SubmissionRecord record : records) {
            if (record.submission() != null && !blank(record.submission().annotatorId())) {
                accountIds.add(record.submission().annotatorId());
            }
        }
        for (AiRepository.AiActionUsage usage : scopedAiUsage) {
            if (!blank(usage.accountId())) {
                accountIds.add(usage.accountId());
            }
        }
        Map<String, Account> accounts = loadAccounts(accountIds);

        List<AiRepository.AiMessageUsageRow> scopedMessageUsage =
                safe(aiRepository.findAnnotationMessageUsage()).stream()
                        .filter(row -> row != null && !blank(row.scopeId())
                                && taskIds.contains(row.scopeId()))
                        .filter(row -> blank(row.scopeType())
                                || "TASK".equalsIgnoreCase(row.scopeType().trim()))
                        .filter(row -> AiSuggestionKeys.normalizeAction(row.action()) != null)
                        .toList();
        int workspaceDraftCount = (int) safe(aiRepository.findAllWorkspaces()).stream()
                .filter(draft -> draft != null && !blank(draft.taskId())
                        && taskIds.contains(draft.taskId()))
                .count();
        List<AnnotationAiBatch> scopedBatches = safe(aiRepository.findAllAnnotationAiBatches())
                .stream()
                .filter(batch -> batch != null && batch.taskId() != null
                        && taskIds.contains(batch.taskId()))
                .toList();
        Map<String, SubmissionRecord> latestSubmissions = latestSubmissionByKey(records);
        AiAdoption adoption = evaluateAdoption(
                scopedBatches,
                safe(aiRepository.findAllAnnotationAiSuggestions()),
                safe(aiRepository.findAllAnnotationAiEvents()),
                latestSubmissions);
        AiUsage aiUsage = buildAiUsageView(scopedAiUsage, accounts, totalAiActions,
                workspaceDraftCount, buildModelUsage(scopedMessageUsage), adoption);

        // 关系类型统计与图结构指标。
        Map<String, Integer> relationTypeCounts = collectRelationTypeCounts(records);
        List<RelationTypeCount> relationTypes = relationTypeCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> new RelationTypeCount(entry.getKey(),
                        relationTypeLabel(entry.getKey()), entry.getValue()))
                .toList();
        GraphMetrics graphMetrics = computeGraphMetrics(
                records, relationTypeCounts, effectiveDiagramContents);

        // 按轮次分组做一致度与冲突分析。
        Map<String, List<SubmissionRecord>> byRound = new LinkedHashMap<>();
        for (SubmissionRecord record : records) {
            byRound.computeIfAbsent(record.round().roundId(), key -> new ArrayList<>()).add(record);
        }
        Map<String, StageAccumulator> stageAccumulators = new LinkedHashMap<>();
        for (String stage : List.of(STAGE_ELEMENT, STAGE_RELATION, STAGE_DIAGRAM)) {
            stageAccumulators.put(stage, new StageAccumulator());
        }
        Map<String, Integer> conflictTypeCounts = new LinkedHashMap<>();
        Map<String, List<Double>> annotatorPairScores = new LinkedHashMap<>();
        List<Double> allAgreementSamples = new ArrayList<>();
        Map<String, TaskMetrics> taskMetrics = new LinkedHashMap<>();
        int totalConflicts = 0;
        int totalResolvedConflicts = 0;

        for (Map.Entry<String, List<SubmissionRecord>> entry : byRound.entrySet()) {
            List<SubmissionRecord> group = entry.getValue();
            if (group.isEmpty()) {
                continue;
            }
            SubmissionRecord first = group.get(0);
            String taskKey = first.task().taskId();
            TaskMetrics metrics = taskMetrics.computeIfAbsent(taskKey, key -> new TaskMetrics());
            metrics.submissionCount += group.size();
            String docText = first.documentText() == null ? "" : first.documentText();

            int elementConflicts = 0;
            int relationConflicts = 0;
            int diagramConflicts = 0;
            List<Double> roundSamples = new ArrayList<>();

            // 要素/切分阶段：使用 IntervalRule 的区间一致度，冲突块计入要素阶段。
            List<IntervalAnnotation> annotations = new ArrayList<>();
            boolean hasElementData = false;
            for (SubmissionRecord record : group) {
                String annotatorId = record.submission().annotatorId();
                String annotatorName = accountName(annotatorId, accounts);
                try {
                    IntervalAnnotationExtractor.Extraction extraction = IntervalAnnotationExtractor.analyze(
                            annotatorId, annotatorName, record.content(), docText);
                    if (extraction != null && extraction.annotation() != null) {
                        annotations.add(extraction.annotation());
                        if (extraction.annotation().elements() != null
                                && !extraction.annotation().elements().isEmpty()) {
                            hasElementData = true;
                        }
                    }
                } catch (RuntimeException ignored) {
                    // 单条提交内容异常不影响整体统计。
                }
            }
            if (group.size() >= 2 && annotations.size() >= 2 && hasElementData && !docText.isEmpty()) {
                try {
                    IntervalResult result = intervalRule.analyze(annotations, docText);
                    if (result != null) {
                        double agreement = clampPercent(result.agreement());
                        stageAccumulators.get(STAGE_ELEMENT).add(agreement, 0);
                        roundSamples.add(agreement);
                        boolean pairRecorded = false;
                        if (result.pairs() != null) {
                            for (IntervalPairAgreement pair : result.pairs()) {
                                if (pair == null) {
                                    continue;
                                }
                                double value = clampPercent(pair.agreement());
                                accumulatePair(annotatorPairScores, pair.leftAnnotatorId(), value);
                                accumulatePair(annotatorPairScores, pair.rightAnnotatorId(), value);
                                pairRecorded = true;
                            }
                        }
                        if (!pairRecorded) {
                            for (IntervalAnnotation annotation : annotations) {
                                if (annotation != null) {
                                    accumulatePair(annotatorPairScores, annotation.annotatorId(), agreement);
                                }
                            }
                        }
                        elementConflicts = result.blocks() == null ? 0 : result.blocks().size();
                        stageAccumulators.get(STAGE_ELEMENT).addConflict(elementConflicts);
                        if (elementConflicts > 0) {
                            conflictTypeCounts.merge(CONFLICT_ELEMENT, elementConflicts, Integer::sum);
                        }
                    }
                } catch (RuntimeException ignored) {
                    // 区间规则异常时跳过本轮要素一致度。
                }
            }

            // 关系阶段：按成员集合（要素）与关系类型比对，区分成员不一致与关系判断分歧。
            if (group.size() >= 2) {
                Map<String, Map<String, Set<String>>> relationTypesByAnnotator = new LinkedHashMap<>();
                Map<String, Set<String>> relationSignatures = new LinkedHashMap<>();
                boolean anyRelation = false;
                for (SubmissionRecord record : group) {
                    String annotatorId = record.submission().annotatorId();
                    if (blank(annotatorId)) {
                        annotatorId = "anon:" + record.submission().submissionId();
                    }
                    Map<String, Set<String>> typesByMember = new LinkedHashMap<>();
                    Set<String> signatures = new LinkedHashSet<>();
                    for (RelationInfo relation : extractRelations(record.content())) {
                        if (relation.memberKey().isEmpty()) {
                            continue;
                        }
                        anyRelation = true;
                        String type = relation.type().isEmpty() ? "?" : relation.type();
                        typesByMember.computeIfAbsent(relation.memberKey(), key -> new LinkedHashSet<>())
                                .add(type);
                        signatures.add(relation.signature());
                    }
                    relationTypesByAnnotator.put(annotatorId, typesByMember);
                    relationSignatures.put(annotatorId, signatures);
                }
                if (anyRelation) {
                    Set<String> memberKeys = new LinkedHashSet<>();
                    for (Map<String, Set<String>> typesByMember : relationTypesByAnnotator.values()) {
                        memberKeys.addAll(typesByMember.keySet());
                    }
                    for (String memberKey : memberKeys) {
                        boolean allPresent = true;
                        Set<String> firstTypes = null;
                        boolean sameTypes = true;
                        for (Map<String, Set<String>> typesByMember : relationTypesByAnnotator.values()) {
                            Set<String> types = typesByMember.get(memberKey);
                            if (types == null || types.isEmpty()) {
                                allPresent = false;
                                break;
                            }
                            if (firstTypes == null) {
                                firstTypes = types;
                            } else if (!firstTypes.equals(types)) {
                                sameTypes = false;
                            }
                        }
                        if (!allPresent) {
                            relationConflicts++;
                            conflictTypeCounts.merge(CONFLICT_RELATION_MEMBER, 1, Integer::sum);
                        } else if (!sameTypes) {
                            relationConflicts++;
                            conflictTypeCounts.merge(CONFLICT_RELATION_JUDGMENT, 1, Integer::sum);
                        }
                    }
                    double pairSum = 0.0;
                    int pairCount = 0;
                    List<String> annotatorIds = new ArrayList<>(relationSignatures.keySet());
                    for (int i = 0; i < annotatorIds.size(); i++) {
                        for (int j = i + 1; j < annotatorIds.size(); j++) {
                            String leftId = annotatorIds.get(i);
                            String rightId = annotatorIds.get(j);
                            double agreement = 100.0 * jaccard(
                                    relationSignatures.get(leftId), relationSignatures.get(rightId));
                            agreement = clampPercent(agreement);
                            pairSum += agreement;
                            pairCount++;
                            accumulatePair(annotatorPairScores, leftId, agreement);
                            accumulatePair(annotatorPairScores, rightId, agreement);
                        }
                    }
                    stageAccumulators.get(STAGE_RELATION).addConflict(relationConflicts);
                    if (pairCount > 0) {
                        double average = pairSum / pairCount;
                        stageAccumulators.get(STAGE_RELATION).add(average, 0);
                        roundSamples.add(average);
                    }
                }
            }

            // 图示阶段：解析提交内容中的 diagram 节点/关系节点/边指纹计算一致度。
            if (group.size() >= 2) {
                boolean anyDiagram = false;
                Map<String, Set<String>> diagramTokens = new LinkedHashMap<>();
                for (SubmissionRecord record : group) {
                    String annotatorId = record.submission().annotatorId();
                    if (blank(annotatorId)) {
                        annotatorId = "anon:" + record.submission().submissionId();
                    }
                    AnnotationContent content = effectiveDiagramContents.getOrDefault(
                            record, record.content());
                    boolean hasDiagram = content.diagram() != null && !content.diagram().isEmpty();
                    anyDiagram = anyDiagram || hasDiagram;
                    diagramTokens.put(annotatorId, extractDiagramTokens(content));
                }
                if (anyDiagram) {
                    Set<Set<String>> distinct = new HashSet<>();
                    for (Set<String> tokens : diagramTokens.values()) {
                        distinct.add(tokens);
                    }
                    boolean difference = distinct.size() > 1;
                    if (difference) {
                        diagramConflicts = 1;
                        conflictTypeCounts.merge(CONFLICT_DIAGRAM, 1, Integer::sum);
                    }
                    double pairSum = 0.0;
                    int pairCount = 0;
                    List<String> annotatorIds = new ArrayList<>(diagramTokens.keySet());
                    for (int i = 0; i < annotatorIds.size(); i++) {
                        for (int j = i + 1; j < annotatorIds.size(); j++) {
                            String leftId = annotatorIds.get(i);
                            String rightId = annotatorIds.get(j);
                            double agreement = 100.0 * jaccard(
                                    diagramTokens.get(leftId), diagramTokens.get(rightId));
                            agreement = clampPercent(agreement);
                            pairSum += agreement;
                            pairCount++;
                            accumulatePair(annotatorPairScores, leftId, agreement);
                            accumulatePair(annotatorPairScores, rightId, agreement);
                        }
                    }
                    stageAccumulators.get(STAGE_DIAGRAM).addConflict(diagramConflicts);
                    if (pairCount > 0) {
                        double average = pairSum / pairCount;
                        stageAccumulators.get(STAGE_DIAGRAM).add(average, 0);
                        roundSamples.add(average);
                    }
                }
            }

            int roundConflicts = elementConflicts + relationConflicts + diagramConflicts;
            totalConflicts += roundConflicts;
            metrics.conflicts += roundConflicts;
            metrics.elementConflicts += elementConflicts;
            metrics.relationConflicts += relationConflicts;
            metrics.diagramConflicts += diagramConflicts;
            metrics.agreementSamples.addAll(roundSamples);
            allAgreementSamples.addAll(roundSamples);

            // 已裁定冲突：以本轮裁定记录数为上界，避免把历史裁定算作未决冲突。
            List<AdjudicationRecord> decisions = roundDecisions.getOrDefault(
                    entry.getKey(), List.of());
            Set<String> decidedKeys = new LinkedHashSet<>();
            int unnamedDecisions = 0;
            for (AdjudicationRecord decision : decisions) {
                if (decision == null) {
                    continue;
                }
                if (!blank(decision.conflictId())) {
                    decidedKeys.add(decision.conflictId());
                } else if (!blank(decision.decisionId())) {
                    decidedKeys.add(decision.decisionId());
                } else {
                    unnamedDecisions++;
                }
            }
            int resolved = Math.min(roundConflicts, decidedKeys.size() + unnamedDecisions);
            totalResolvedConflicts += resolved;
            metrics.resolvedConflicts += resolved;
        }

        // 一致度汇总：三个阶段始终返回字段，无样本时为 0。
        double averageAgreement = allAgreementSamples.isEmpty() ? 0.0
                : round1(mean(allAgreementSamples));
        List<StageAgreement> byStage = new ArrayList<>();
        byStage.add(stageAgreement(STAGE_ELEMENT, "要素", stageAccumulators.get(STAGE_ELEMENT)));
        byStage.add(stageAgreement(STAGE_RELATION, "关系", stageAccumulators.get(STAGE_RELATION)));
        byStage.add(stageAgreement(STAGE_DIAGRAM, "图示", stageAccumulators.get(STAGE_DIAGRAM)));

        List<ConflictTypeCount> conflictTypes = conflictTypeCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> new ConflictTypeCount(entry.getKey(),
                        CONFLICT_LABELS.getOrDefault(entry.getKey(), "其他分歧"),
                        entry.getValue()))
                .toList();

        // 标注员画像：提交数、AI 调用数、关系总数与两两一致度均值。
        Map<String, ProfileAccumulator> profiles = new LinkedHashMap<>();
        for (String profileAccountId : accountIds) {
            profiles.computeIfAbsent(profileAccountId, key -> new ProfileAccumulator());
        }
        for (SubmissionRecord record : records) {
            String annotatorId = record.submission().annotatorId();
            if (blank(annotatorId)) {
                continue;
            }
            ProfileAccumulator profile = profiles.computeIfAbsent(annotatorId, key -> new ProfileAccumulator());
            profile.submissionCount++;
            profile.relationCount += rawRelationCount(record.content());
        }
        for (AiRepository.AiActionUsage usage : scopedAiUsage) {
            if (blank(usage.accountId())) {
                continue;
            }
            ProfileAccumulator profile = profiles.computeIfAbsent(
                    usage.accountId(), key -> new ProfileAccumulator());
            profile.aiActionCount += (int) usage.count();
        }
        for (Map.Entry<String, List<Double>> entry : annotatorPairScores.entrySet()) {
            ProfileAccumulator profile = profiles.get(entry.getKey());
            if (profile != null && !entry.getValue().isEmpty()) {
                profile.pairScores.addAll(entry.getValue());
            }
        }
        List<AnnotatorProfile> annotators = profiles.entrySet().stream()
                .map(entry -> new AnnotatorProfile(
                        entry.getKey(),
                        accountName(entry.getKey(), accounts),
                        entry.getValue().submissionCount,
                        entry.getValue().aiActionCount,
                        entry.getValue().relationCount,
                        entry.getValue().pairScores.isEmpty() ? null
                                : round1(mean(entry.getValue().pairScores))))
                .sorted(Comparator.comparingInt(AnnotatorProfile::submissionCount).reversed()
                        .thenComparing(AnnotatorProfile::name)
                        .thenComparing(AnnotatorProfile::annotatorId))
                .toList();

        // 复核优先级：按风险排序取前 8；已确认且无未决冲突的任务不再进入待复核列表。
        List<ReviewPriority> allPriorities = new ArrayList<>();
        Map<String, AnnotationTask> taskById = scopedTasks.stream()
                .filter(task -> task != null && !blank(task.taskId()))
                .collect(Collectors.toMap(AnnotationTask::taskId, Function.identity(),
                        (left, right) -> left, LinkedHashMap::new));
        Map<String, Integer> taskSubmissionCounts = new HashMap<>();
        Map<String, Double> taskRelationSums = new HashMap<>();
        for (SubmissionRecord record : records) {
            String taskKey = record.task().taskId();
            taskSubmissionCounts.merge(taskKey, 1, Integer::sum);
            taskRelationSums.merge(taskKey, (double) rawRelationCount(record.content()), Double::sum);
        }
        for (Map.Entry<String, TaskMetrics> entry : taskMetrics.entrySet()) {
            TaskMetrics metrics = entry.getValue();
            if (metrics.submissionCount <= 0) {
                continue;
            }
            AnnotationTask task = taskById.get(entry.getKey());
            int pending = Math.max(0, metrics.conflicts - metrics.resolvedConflicts);
            if (task != null && task.status() == TaskStatus.CONFIRMED && pending == 0) {
                continue;
            }
            boolean hasAgreement = !metrics.agreementSamples.isEmpty();
            double taskAgreement = hasAgreement ? round1(mean(metrics.agreementSamples)) : 0.0;
            int submissionCount = taskSubmissionCounts.getOrDefault(entry.getKey(), metrics.submissionCount);
            double avgRelations = submissionCount == 0 ? 0.0
                    : taskRelationSums.getOrDefault(entry.getKey(), 0.0) / submissionCount;
            double riskScore = pending * 12.0;
            if (hasAgreement) {
                riskScore += Math.max(0.0, 80.0 - taskAgreement) * 0.5;
            }
            riskScore += Math.min(10.0, metrics.relationConflicts * 2.0);
            riskScore += Math.min(6.0, Math.max(0.0, avgRelations - 4.0));
            if (submissionCount == 1) {
                riskScore += 6.0;
            }
            if (hasAgreement && taskAgreement < 70.0 && pending > 0) {
                riskScore += 8.0;
            }
            String riskLevel = riskScore >= 35.0 ? "HIGH" : riskScore >= 15.0 ? "MEDIUM" : "LOW";
            List<String> reasons = new ArrayList<>();
            if (pending > 0) {
                reasons.add("未决冲突 " + pending + " 项");
            }
            if (metrics.relationConflicts > 0) {
                reasons.add("关系分歧 " + metrics.relationConflicts + " 项");
            }
            if (metrics.diagramConflicts > 0) {
                reasons.add("图示不一致 " + metrics.diagramConflicts + " 项");
            }
            if (metrics.elementConflicts > 0) {
                reasons.add("切分/要素分歧 " + metrics.elementConflicts + " 项");
            }
            if (hasAgreement && taskAgreement < 75.0) {
                reasons.add("平均一致度偏低");
            }
            if (submissionCount == 1) {
                reasons.add("仅 1 份有效提交，缺少交叉校验");
            }
            if (avgRelations > 8.0) {
                reasons.add("关系结构较复杂");
            }
            if (reasons.isEmpty()) {
                reasons.add("标注一致度良好，暂无待处理冲突");
            }
            String documentId = task == null || taskDocumentIds(task).isEmpty()
                    ? "" : taskDocumentIds(task).get(0);
            Document document = documents.get(documentId);
            String taskName = task == null || blank(task.name()) ? "未命名任务" : task.name();
            allPriorities.add(new ReviewPriority(
                    entry.getKey(),
                    taskName,
                    documentId,
                    documentTitle(documentId, document),
                    riskLevel,
                    pending,
                    taskAgreement,
                    List.copyOf(reasons)));
        }
        allPriorities.sort(Comparator
                .comparingInt((ReviewPriority priority) -> riskOrder(priority.riskLevel()))
                .thenComparing(Comparator.comparingInt(ReviewPriority::pendingConflicts).reversed())
                .thenComparingDouble(ReviewPriority::averageAgreement)
                .thenComparing(ReviewPriority::taskId));
        List<ReviewPriority> reviewPriorities = allPriorities.size() > 8
                ? new ArrayList<>(allPriorities.subList(0, 8)) : allPriorities;
        int reviewPriorityCount = (int) reviewPriorities.stream()
                .filter(priority -> !"LOW".equals(priority.riskLevel())).count();

        Set<String> documentIdsInScope = new LinkedHashSet<>();
        for (AnnotationTask task : scopedTasks) {
            documentIdsInScope.addAll(taskDocumentIds(task));
        }
        for (SubmissionRecord record : records) {
            if (!blank(record.documentId())) {
                documentIdsInScope.add(record.documentId());
            }
        }
        AnnotationOverview overview = new AnnotationOverview(
                (int) scopedTasks.stream().filter(Objects::nonNull).count(),
                documentIdsInScope.size(),
                annotators.size(),
                records.size(),
                totalAiActions,
                totalConflicts,
                totalResolvedConflicts,
                reviewPriorityCount);

        DecisionStats decisionStats = buildDecisionStats(scopedDecisions);
        QualityMetrics qualityMetrics = buildQualityMetrics(
                scopedTasks, diagramLookup, roundContexts);
        String generatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
                .format(GENERATED_AT_FORMAT);
        return AppResult.ok(new AnnotationAnalyticsView(
                generatedAt,
                overview,
                aiUsage,
                new AgreementView(averageAgreement, List.copyOf(byStage)),
                List.copyOf(conflictTypes),
                List.copyOf(relationTypes),
                graphMetrics,
                List.copyOf(reviewPriorities),
                List.copyOf(annotators),
                decisionStats,
                qualityMetrics));
    }

    private AiUsage buildAiUsageView(
            List<AiRepository.AiActionUsage> usageRows,
            Map<String, Account> accounts,
            int totalActions,
            int workspaceDraftCount,
            List<ModelUsage> byModel,
            AiAdoption adoption) {
        Map<String, Integer> actionCounts = new LinkedHashMap<>();
        Map<String, Set<String>> actionAnnotators = new HashMap<>();
        Map<String, Integer> annotatorCounts = new LinkedHashMap<>();
        for (AiRepository.AiActionUsage usage : usageRows) {
            String action = usage.action() == null ? "" : usage.action().trim().toUpperCase(Locale.ROOT);
            if (!ANNOTATION_AI_ACTIONS.contains(action)) {
                continue;
            }
            int count = (int) Math.max(0, usage.count());
            if (count <= 0) {
                continue;
            }
            actionCounts.merge(action, count, Integer::sum);
            if (!blank(usage.accountId())) {
                actionAnnotators.computeIfAbsent(action, key -> new LinkedHashSet<>())
                        .add(usage.accountId());
                annotatorCounts.merge(usage.accountId(), count, Integer::sum);
            }
        }
        List<AiActionStat> byAction = actionCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> new AiActionStat(
                        entry.getKey(),
                        aiActionLabel(entry.getKey()),
                        entry.getValue(),
                        actionAnnotators.getOrDefault(entry.getKey(), Set.of()).size()))
                .toList();
        List<AiAnnotatorStat> byAnnotator = annotatorCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> new AiAnnotatorStat(
                        entry.getKey(),
                        accountName(entry.getKey(), accounts),
                        entry.getValue()))
                .toList();
        return new AiUsage(
                true,
                totalActions,
                List.copyOf(byAction),
                List.copyOf(byAnnotator),
                "统计自 AI 标注生成记录（按调用次数）",
                workspaceDraftCount,
                byModel == null ? List.of() : List.copyOf(byModel),
                adoption);
    }

    private static String aiActionLabel(String action) {
        return AI_ACTION_LABELS.getOrDefault(action, action);
    }

    private static StageAgreement stageAgreement(String stage, String label, StageAccumulator accumulator) {
        if (accumulator == null || accumulator.count == 0) {
            return new StageAgreement(stage, label, 0.0, accumulator == null ? 0 : accumulator.conflicts);
        }
        return new StageAgreement(stage, label, round1(accumulator.sum / accumulator.count), accumulator.conflicts);
    }

    private static int riskOrder(String riskLevel) {
        if ("HIGH".equals(riskLevel)) {
            return 0;
        }
        if ("MEDIUM".equals(riskLevel)) {
            return 1;
        }
        return 2;
    }

    private static void accumulatePair(Map<String, List<Double>> target, String annotatorId, double value) {
        if (blank(annotatorId)) {
            return;
        }
        target.computeIfAbsent(annotatorId, key -> new ArrayList<>()).add(value);
    }

    private static double jaccard(Set<String> left, Set<String> right) {
        Set<String> a = left == null ? Set.of() : left;
        Set<String> b = right == null ? Set.of() : right;
        if (a.isEmpty() && b.isEmpty()) {
            return 1.0;
        }
        Set<String> union = new HashSet<>(a);
        union.addAll(b);
        if (union.isEmpty()) {
            return 1.0;
        }
        int intersection = 0;
        for (String value : a) {
            if (b.contains(value)) {
                intersection++;
            }
        }
        return (double) intersection / union.size();
    }

    private GraphMetrics computeGraphMetrics(
            List<SubmissionRecord> records, Map<String, Integer> relationTypeCounts,
            Map<SubmissionRecord, AnnotationContent> effectiveDiagramContents) {
        if (records.isEmpty()) {
            return new GraphMetrics(0, 0.0, 0.0, 0.0, 0, 0, 0.0, 0.0, 0.0, 0.0, 0.0);
        }
        int totalNodes = 0;
        int totalRelations = 0;
        int totalEdges = 0;
        int isolatedNodes = 0;
        int maxChainDepth = 0;
        double densitySum = 0.0;
        int densityCount = 0;
        for (SubmissionRecord record : records) {
            AnnotationContent effectiveContent = effectiveDiagramContents == null ? null
                    : effectiveDiagramContents.get(record);
            SubmissionGraph graph = analyzeSubmissionGraph(
                    effectiveContent == null ? record.content() : effectiveContent);
            totalNodes += graph.nodes;
            totalRelations += graph.relations;
            totalEdges += graph.edges;
            isolatedNodes += graph.isolated;
            maxChainDepth = Math.max(maxChainDepth, graph.chainDepth);
            if (graph.nodes >= 2) {
                densitySum += graph.density;
                densityCount++;
            }
        }
        int count = records.size();
        int totalRelationsTyped = relationTypeCounts.values().stream().mapToInt(Integer::intValue).sum();
        double supportRatio = 0.0;
        double attackRatio = 0.0;
        double combinationRatio = 0.0;
        double otherRatio = 0.0;
        if (totalRelationsTyped > 0) {
            supportRatio = round1(relationTypeCounts.getOrDefault("S", 0) * 100.0 / totalRelationsTyped);
            attackRatio = round1(relationTypeCounts.getOrDefault("A", 0) * 100.0 / totalRelationsTyped);
            combinationRatio = round1(relationTypeCounts.getOrDefault("J", 0) * 100.0 / totalRelationsTyped);
            otherRatio = round1(Math.max(0.0, 100.0 - supportRatio - attackRatio - combinationRatio));
        }
        return new GraphMetrics(
                count,
                round1(totalNodes / (double) count),
                round1(totalRelations / (double) count),
                round1(totalEdges / (double) count),
                isolatedNodes,
                maxChainDepth,
                densityCount == 0 ? 0.0 : round2(densitySum / densityCount),
                supportRatio,
                attackRatio,
                combinationRatio,
                otherRatio);
    }

    private SubmissionGraph analyzeSubmissionGraph(AnnotationContent content) {
        List<RelationInfo> relations = extractRelations(content);
        int relationCount = content.relations() == null ? 0
                : (int) content.relations().stream().filter(Objects::nonNull).count();
        Set<String> nodeIds = new LinkedHashSet<>();
        List<String[]> edgePairs = new ArrayList<>();
        int edgeCount = 0;
        if (content.diagram() != null) {
            for (Object diagramObject : content.diagram()) {
                if (!(diagramObject instanceof Map<?, ?> diagram)) {
                    continue;
                }
                collectNodeIds(diagram.get("nodes"), nodeIds);
                collectNodeIds(diagram.get("relNodes"), nodeIds);
                Object edgesObject = diagram.get("edges");
                if (edgesObject instanceof List<?> edges) {
                    for (Object edge : edges) {
                        if (edge instanceof Map<?, ?> edgeMap) {
                            String from = stringOf(edgeMap.get("from"));
                            if (from.isEmpty()) {
                                from = stringOf(edgeMap.get("source"));
                            }
                            String to = stringOf(edgeMap.get("to"));
                            if (to.isEmpty()) {
                                to = stringOf(edgeMap.get("target"));
                            }
                            edgeCount++;
                            if (!from.isEmpty() && !to.isEmpty()) {
                                edgePairs.add(new String[] {from, to});
                                nodeIds.add(from);
                                nodeIds.add(to);
                            }
                        } else if (edge != null) {
                            edgeCount++;
                            parseEdgeString(String.valueOf(edge), edgePairs, nodeIds);
                        }
                    }
                }
            }
        }
        // 无图示节点时回退到关系成员作为节点；没有显式图示边时按关系成员链补边。
        boolean hasDiagramNodes = !nodeIds.isEmpty();
        if (!hasDiagramNodes) {
            for (RelationInfo relation : relations) {
                nodeIds.addAll(relation.members());
            }
        }
        if (edgeCount == 0) {
            for (RelationInfo relation : relations) {
                List<String> members = relation.members();
                nodeIds.addAll(members);
                for (int index = 1; index < members.size(); index++) {
                    edgePairs.add(new String[] {members.get(index - 1), members.get(index)});
                    edgeCount++;
                }
            }
        }
        Set<String> endpoints = new HashSet<>();
        for (String[] pair : edgePairs) {
            endpoints.add(pair[0]);
            endpoints.add(pair[1]);
        }
        int isolated = 0;
        for (String nodeId : nodeIds) {
            if (!endpoints.contains(nodeId)) {
                isolated++;
            }
        }
        int nodes = nodeIds.size();
        double density = nodes >= 2 ? edgeCount / (nodes * (nodes - 1) / 2.0) : 0.0;

        // 支持/反对关系构图的简单 DFS 最长链。
        Map<String, Set<String>> adjacency = new LinkedHashMap<>();
        for (RelationInfo relation : relations) {
            if (!"S".equals(relation.type()) && !"A".equals(relation.type())) {
                continue;
            }
            List<String> members = relation.members();
            for (int index = 1; index < members.size(); index++) {
                String left = members.get(index - 1);
                String right = members.get(index);
                adjacency.computeIfAbsent(left, key -> new LinkedHashSet<>()).add(right);
                adjacency.computeIfAbsent(right, key -> new LinkedHashSet<>()).add(left);
            }
        }
        int chainDepth = 0;
        for (String node : adjacency.keySet()) {
            chainDepth = Math.max(chainDepth, longestPath(node, new HashSet<>(), adjacency));
        }
        return new SubmissionGraph(nodes, relationCount, edgeCount, isolated, chainDepth, density);
    }

    private static int longestPath(String node, Set<String> visited, Map<String, Set<String>> adjacency) {
        visited.add(node);
        int best = 0;
        for (String next : adjacency.getOrDefault(node, Set.of())) {
            if (!visited.contains(next)) {
                best = Math.max(best, 1 + longestPath(next, visited, adjacency));
            }
        }
        visited.remove(node);
        return best;
    }

    private static void collectNodeIds(Object value, Set<String> target) {
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    String id = stringOf(map.get("id"));
                    if (id.isEmpty()) {
                        id = stringOf(map.get("nodeId"));
                    }
                    if (!id.isEmpty()) {
                        target.add(id);
                    }
                } else if (item != null) {
                    String id = String.valueOf(item).trim();
                    if (!id.isEmpty()) {
                        target.add(id);
                    }
                }
            }
        }
    }

    private static void parseEdgeString(String raw, List<String[]> edgePairs, Set<String> nodeIds) {
        String value = raw == null ? "" : raw.trim();
        int arrow = value.indexOf("->");
        if (arrow < 0) {
            arrow = value.indexOf("→");
            if (arrow < 0) {
                return;
            }
            String from = value.substring(0, arrow).trim();
            String to = value.substring(arrow + 1).trim();
            if (!from.isEmpty() && !to.isEmpty()) {
                edgePairs.add(new String[] {from, to});
                nodeIds.add(from);
                nodeIds.add(to);
            }
            return;
        }
        String from = value.substring(0, arrow).trim();
        String to = value.substring(arrow + 2).trim();
        if (!from.isEmpty() && !to.isEmpty()) {
            edgePairs.add(new String[] {from, to});
            nodeIds.add(from);
            nodeIds.add(to);
        }
    }

    private static int rawRelationCount(AnnotationContent content) {
        if (content == null || content.relations() == null) {
            return 0;
        }
        int count = 0;
        for (Map<String, Object> relation : content.relations()) {
            if (relation != null) {
                count++;
            }
        }
        return count;
    }

    private Map<String, Integer> collectRelationTypeCounts(List<SubmissionRecord> records) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (SubmissionRecord record : records) {
            AnnotationContent content = record.content();
            if (content == null || content.relations() == null) {
                continue;
            }
            for (Map<String, Object> relation : content.relations()) {
                if (relation == null) {
                    continue;
                }
                String type = stringOf(relation.get("type")).trim().toUpperCase(Locale.ROOT);
                if (!type.isEmpty()) {
                    counts.merge(type, 1, Integer::sum);
                }
            }
        }
        return counts;
    }

    private List<RelationInfo> extractRelations(AnnotationContent content) {
        if (content == null || content.relations() == null || content.relations().isEmpty()) {
            return List.of();
        }
        List<RelationInfo> relations = new ArrayList<>();
        for (Map<String, Object> relation : content.relations()) {
            if (relation == null) {
                continue;
            }
            List<String> members = relationMembers(relation);
            if (members.isEmpty()) {
                continue;
            }
            String type = stringOf(relation.get("type")).trim().toUpperCase(Locale.ROOT);
            List<String> sortedMembers = new ArrayList<>(members);
            sortedMembers.sort(String::compareTo);
            String memberKey = String.join("|", sortedMembers);
            String signature = (type.isEmpty() ? "?" : type) + "|" + memberKey;
            relations.add(new RelationInfo(memberKey, type, signature, List.copyOf(members)));
        }
        return relations;
    }

    private static List<String> relationMembers(Map<String, Object> relation) {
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
        return ids.stream().distinct().toList();
    }

    private static Set<String> extractDiagramTokens(AnnotationContent content) {
        Set<String> tokens = new LinkedHashSet<>();
        if (content == null || content.diagram() == null) {
            return tokens;
        }
        for (Object diagramObject : content.diagram()) {
            if (!(diagramObject instanceof Map<?, ?> diagram)) {
                continue;
            }
            collectTokens(diagram.get("nodes"), "N:", tokens);
            collectTokens(diagram.get("relNodes"), "R:", tokens);
            Object edgesObject = diagram.get("edges");
            if (edgesObject instanceof List<?> edges) {
                for (Object edge : edges) {
                    if (edge instanceof Map<?, ?> edgeMap) {
                        String from = stringOf(edgeMap.get("from"));
                        if (from.isEmpty()) {
                            from = stringOf(edgeMap.get("source"));
                        }
                        String to = stringOf(edgeMap.get("to"));
                        if (to.isEmpty()) {
                            to = stringOf(edgeMap.get("target"));
                        }
                        if (!from.isEmpty() && !to.isEmpty()) {
                            tokens.add("E:" + from + "->" + to);
                        }
                    } else if (edge != null) {
                        tokens.add("E:" + String.valueOf(edge).trim());
                    }
                }
            }
        }
        return tokens;
    }

    private static void collectTokens(Object value, String prefix, Set<String> target) {
        if (!(value instanceof List<?> list)) {
            return;
        }
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                String id = stringOf(map.get("id"));
                if (id.isEmpty()) {
                    id = stringOf(map.get("nodeId"));
                }
                if (!id.isEmpty()) {
                    target.add(prefix + id);
                }
            } else if (item != null) {
                String id = String.valueOf(item).trim();
                if (!id.isEmpty()) {
                    target.add(prefix + id);
                }
            }
        }
    }

    private static String relationTypeLabel(String type) {
        if (type == null) {
            return "其他";
        }
        return switch (type.trim().toUpperCase(Locale.ROOT)) {
            case "S" -> "支持";
            case "A" -> "反对";
            case "J" -> "组合";
            case "M" -> "匹配";
            case "I" -> "同一";
            default -> type;
        };
    }

    private AnnotationContent parseContent(String contentJson) {
        if (contentJson == null || contentJson.isBlank()) {
            return payloadAdapter.empty();
        }
        try {
            AnnotationContent content = payloadAdapter.fromStorageJson(contentJson);
            return content == null ? payloadAdapter.empty() : payloadAdapter.merge(content, null);
        } catch (RuntimeException ignored) {
            return payloadAdapter.empty();
        }
    }

    // =====================================================================
    // 3. 标注员个人反馈
    // =====================================================================

    @Transactional
    public AppResult<AnnotatorFeedbackView> annotationMe(String credential) {
        Auth auth = authenticateAnyRole(credential, Set.of(IdentityType.ANNOTATOR),
                "只有标注员可以查看个人反馈");
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        String accountId = auth.account().accountId();
        String name = auth.account().name() == null || auth.account().name().isBlank()
                ? accountId : auth.account().name();

        List<AnnotationTask> allTasks = safe(taskRepository.findAll(null, 1, MAX_FETCH).records());
        List<AnnotationTask> scopedTasks = allTasks.stream()
                .filter(Objects::nonNull)
                .filter(task -> !isExcludedTask(task))
                .toList();
        Map<String, Document> documents = new LinkedHashMap<>();
        Map<String, String> documentTexts = new HashMap<>();
        for (AnnotationTask task : scopedTasks) {
            for (String documentId : taskDocumentIds(task)) {
                if (!documents.containsKey(documentId)) {
                    Document document = documentRepository.findById(documentId).orElse(null);
                    documents.put(documentId, document);
                    documentTexts.put(documentId, document == null ? "" : documentText(document));
                }
            }
        }
        Map<String, SubmissionRecord> submissionMap = new LinkedHashMap<>();
        for (AnnotationTask task : scopedTasks) {
            for (String documentId : taskDocumentIds(task)) {
                String docTitle = documentTitle(documentId, documents.get(documentId));
                String docText = documentTexts.getOrDefault(documentId, "");
                for (TaskRound round : safe(taskRepository.findRounds(task.taskId(), documentId))) {
                    if (round == null || blank(round.roundId())) {
                        continue;
                    }
                    for (Submission submission : safe(annotationRepository.findSubmissionsByRound(
                            round.roundId(), accountId))) {
                        if (!RoundPolicy.active(submission) || !accountId.equals(submission.annotatorId())) {
                            continue;
                        }
                        if (!blank(submission.roundId()) && !round.roundId().equals(submission.roundId())) {
                            continue;
                        }
                        String key = submissionKey(submission, round, documentId);
                        if (key == null || submissionMap.containsKey(key)) {
                            continue;
                        }
                        submissionMap.putIfAbsent(key, new SubmissionRecord(
                                task, round, submission, parseContent(submission.content()),
                                documentId, docTitle, docText));
                    }
                }
            }
        }
        List<SubmissionRecord> records = new ArrayList<>(submissionMap.values());

        List<AiRepository.AiActionUsage> ownAiUsage = safe(aiRepository.findAnnotationActionUsage())
                .stream()
                .filter(usage -> usage != null && usage.count() > 0
                        && accountId.equals(usage.accountId()) && !blank(usage.action()))
                .toList();
        Map<String, Integer> actionCounts = new LinkedHashMap<>();
        int totalAiActions = 0;
        for (AiRepository.AiActionUsage usage : ownAiUsage) {
            String action = usage.action().trim().toUpperCase(Locale.ROOT);
            if (!ANNOTATION_AI_ACTIONS.contains(action)) {
                continue;
            }
            int count = (int) usage.count();
            actionCounts.merge(action, count, Integer::sum);
            totalAiActions += count;
        }
        List<FeedbackAiAction> aiByAction = actionCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> new FeedbackAiAction(entry.getKey(), aiActionLabel(entry.getKey()), entry.getValue()))
                .toList();

        Map<String, Integer> relationTypeCounts = collectRelationTypeCounts(records);
        int typedRelations = relationTypeCounts.values().stream().mapToInt(Integer::intValue).sum();
        int totalRelations = 0;
        int diagramCount = 0;
        Set<String> taskIds = new LinkedHashSet<>();
        Set<String> documentIds = new LinkedHashSet<>();
        for (SubmissionRecord record : records) {
            if (!blank(record.task().taskId())) {
                taskIds.add(record.task().taskId());
            }
            if (!blank(record.documentId())) {
                documentIds.add(record.documentId());
            }
            if (record.content().diagram() != null && !record.content().diagram().isEmpty()) {
                diagramCount++;
            }
            totalRelations += rawRelationCount(record.content());
        }
        List<RelationTypeCount> relationTypes = relationTypeCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> new RelationTypeCount(entry.getKey(),
                        relationTypeLabel(entry.getKey()), entry.getValue()))
                .toList();

        List<SubmissionRecord> sortedRecords = new ArrayList<>(records);
        sortedRecords.sort(Comparator
                .comparing((SubmissionRecord record) -> record.submission().submittedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(record -> record.submission().submissionId() == null
                        ? "" : record.submission().submissionId()));
        List<RecentSubmission> recentSubmissions = sortedRecords.stream()
                .limit(8)
                .map(record -> new RecentSubmission(
                        record.task().taskId(),
                        taskName(record.task()),
                        record.documentId(),
                        record.documentTitle(),
                        roundLabel(record.round()),
                        record.submission().submittedAt(),
                        rawRelationCount(record.content())))
                .toList();

        AnnotatorFeedbackOverview overview = new AnnotatorFeedbackOverview(
                taskIds.size(),
                documentIds.size(),
                records.size(),
                totalAiActions,
                totalRelations,
                diagramCount);

        List<FeedbackHint> hints = buildFeedbackHints(records, actionCounts,
                totalAiActions, relationTypeCounts, typedRelations);

        List<AiRepository.AiMessageUsageRow> ownMessageUsage =
                safe(aiRepository.findAnnotationMessageUsage()).stream()
                        .filter(row -> row != null && accountId.equals(row.accountId()))
                        .toList();
        int workspaceDraftCount = (int) safe(aiRepository.findAllWorkspaces()).stream()
                .filter(draft -> draft != null && accountId.equals(draft.accountId()))
                .count();
        List<AnnotationAiBatch> ownBatches = safe(aiRepository.findAllAnnotationAiBatches())
                .stream()
                .filter(batch -> batch != null && accountId.equals(batch.accountId()))
                .toList();
        AiAdoption personalAdoption = evaluateAdoption(
                ownBatches,
                safe(aiRepository.findAllAnnotationAiSuggestions()),
                safe(aiRepository.findAllAnnotationAiEvents()),
                latestSubmissionByKey(records));
        Map<String, Account> selfAccounts = new HashMap<>();
        selfAccounts.put(accountId, auth.account());
        AiUsage personalAiUsage = buildAiUsageView(
                ownAiUsage, selfAccounts, totalAiActions, workspaceDraftCount,
                buildModelUsage(ownMessageUsage), personalAdoption);

        return AppResult.ok(new AnnotatorFeedbackView(
                accountId,
                name,
                overview,
                List.copyOf(aiByAction),
                List.copyOf(relationTypes),
                List.copyOf(hints),
                List.copyOf(recentSubmissions),
                personalAiUsage));
    }

    private List<FeedbackHint> buildFeedbackHints(
            List<SubmissionRecord> records,
            Map<String, Integer> actionCounts,
            int totalAiActions,
            Map<String, Integer> relationTypeCounts,
            int totalRelations) {
        List<FeedbackHint> hints = new ArrayList<>();
        if (records.isEmpty() && totalAiActions == 0) {
            hints.add(new FeedbackHint(
                    "暂无标注记录",
                    "还没有提交记录或 AI 标注调用，完成首次标注后将生成个人反馈。",
                    "info"));
            return hints;
        }
        boolean hasWarning = false;

        // 规则 1：AI 调用集中在单一环节。
        if (totalAiActions >= 2 && !actionCounts.isEmpty()) {
            Map.Entry<String, Integer> top = actionCounts.entrySet().stream()
                    .max(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue)
                            .thenComparing(Map.Entry::getKey))
                    .orElse(null);
            if (top != null && top.getValue() * 1.0 / totalAiActions >= 0.6) {
                String label = AI_ACTION_LABELS.getOrDefault(top.getKey(), top.getKey());
                hints.add(new FeedbackHint(
                        "AI 使用",
                        "AI 调用主要集中在「" + label + "」，建议在其他环节也结合 AI 与人工复核。",
                        "info"));
            }
        }

        // 规则 2：支持关系占比过高。
        if (totalRelations >= 3) {
            int support = relationTypeCounts.getOrDefault("S", 0);
            if (support * 1.0 / totalRelations >= 0.6) {
                hints.add(new FeedbackHint(
                        "关系标注",
                        "支持关系占比较高，建议同时检查反对/组合关系是否完整",
                        "info"));
            }
        }

        // 规则 3：近期结构化提交关系数量偏少/偏多。
        List<SubmissionRecord> structured = records.stream()
                .filter(record -> record.round() != null && record.round().type() == RoundType.STRUCTURED)
                .sorted(Comparator.comparing((SubmissionRecord record) -> record.submission().submittedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(3)
                .toList();
        if (!structured.isEmpty()) {
            double avgRelations = structured.stream()
                    .mapToInt(record -> extractRelations(record.content()).size())
                    .average().orElse(0.0);
            if (avgRelations < 2.0) {
                hasWarning = true;
                hints.add(new FeedbackHint(
                        "近期提交关系数偏少",
                        "最近的结构化提交平均关系数为 " + formatPercent(avgRelations)
                                + "，建议检查是否遗漏命题间关系。",
                        "warning"));
            } else if (avgRelations > 12.0) {
                hasWarning = true;
                hints.add(new FeedbackHint(
                        "近期提交关系数偏多",
                        "最近的结构化提交平均关系数为 " + formatPercent(avgRelations)
                                + "，建议复核关系类型与成员引用是否准确。",
                        "warning"));
            }
        }

        if (!hasWarning) {
            hints.add(new FeedbackHint(
                    "标注状态良好",
                    "近期提交关系分布与 AI 使用未见明显异常，请继续保持。",
                    "success"));
        }
        return hints;
    }

    // =====================================================================
    // 既有数据接入：已保存图示、裁定明细、质量指标、AI 采纳与模型用量
    // =====================================================================

    private DiagramLookup loadSavedDiagrams(
            List<RoundContext> roundContexts, List<SubmissionRecord> records) {
        Map<String, Diagram> authoritative = new HashMap<>();
        Map<String, Diagram> annotatorDiagrams = new HashMap<>();
        Set<String> diagramIds = new LinkedHashSet<>();
        Map<String, Set<String>> annotatorsByRound = new LinkedHashMap<>();
        if (roundContexts != null) {
            for (RoundContext context : roundContexts) {
                if (context == null || context.round() == null
                        || blank(context.round().roundId())) {
                    continue;
                }
                Set<String> annotators = annotatorsByRound.computeIfAbsent(
                        context.round().roundId(), key -> new LinkedHashSet<>());
                AnnotationTask task = context.task();
                if (task != null && task.annotatorIds() != null) {
                    for (String annotatorId : task.annotatorIds()) {
                        if (!blank(annotatorId)) {
                            annotators.add(annotatorId);
                        }
                    }
                }
            }
        }
        if (records != null) {
            for (SubmissionRecord record : records) {
                if (record == null || record.round() == null
                        || blank(record.round().roundId())
                        || record.submission() == null
                        || blank(record.submission().annotatorId())) {
                    continue;
                }
                annotatorsByRound.computeIfAbsent(record.round().roundId(),
                                key -> new LinkedHashSet<>())
                        .add(record.submission().annotatorId());
            }
        }
        if (roundContexts != null) {
            Set<String> seenRounds = new LinkedHashSet<>();
            for (RoundContext context : roundContexts) {
                if (context == null || context.round() == null
                        || blank(context.round().roundId())) {
                    continue;
                }
                String roundId = context.round().roundId();
                if (!seenRounds.add(roundId)) {
                    continue;
                }
                Diagram auth = safeAuthoritativeDiagram(roundId);
                if (auth != null) {
                    authoritative.putIfAbsent(roundId, auth);
                    registerDiagramId(diagramIds, auth, "round:" + roundId + ":authoritative");
                }
                boolean foundRoundDiagram = auth != null;
                for (String annotatorId : annotatorsByRound.getOrDefault(roundId, Set.of())) {
                    Diagram own = safeDiagramByRound(roundId, annotatorId);
                    if (own != null) {
                        foundRoundDiagram = true;
                        annotatorDiagrams.putIfAbsent(roundId + "|" + annotatorId, own);
                        registerDiagramId(diagramIds, own,
                                "round:" + roundId + ":annotator:" + annotatorId);
                    }
                }
                if (!foundRoundDiagram) {
                    // 兼容只提供“轮次最新图示”查询的仓储实现。
                    Diagram latest = safeDiagramByRound(roundId, null);
                    if (latest != null) {
                        authoritative.putIfAbsent(roundId, latest);
                        registerDiagramId(diagramIds, latest, "round:" + roundId + ":latest");
                    }
                }
            }
        }
        return new DiagramLookup(authoritative, annotatorDiagrams, diagramIds);
    }

    private Diagram safeAuthoritativeDiagram(String roundId) {
        try {
            Optional<Diagram> found = annotationRepository.findAuthoritativeDiagram(roundId);
            return found == null ? null : found.orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private Diagram safeDiagramByRound(String roundId, String annotatorId) {
        try {
            Optional<Diagram> found = annotationRepository.findDiagramByRound(roundId, annotatorId);
            return found == null ? null : found.orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void registerDiagramId(Set<String> target, Diagram diagram, String fallback) {
        if (diagram == null) {
            return;
        }
        String id = blank(diagram.diagramId()) ? fallback : diagram.diagramId().trim();
        if (!blank(id)) {
            target.add(id);
        }
    }

    /**
     * 把保存的图示（layout JSON 优先，退化用 nodes/edges 列表）转换为与提交内容
     * 相同的 diagram 载荷结构，便于复用现有图形指标与指纹比较逻辑。
     */
    private AnnotationContent withSavedDiagram(AnnotationContent base, Diagram diagram) {
        if (diagram == null) {
            return base;
        }
        List<Map<String, Object>> diagrams = new ArrayList<>();
        if (!blank(diagram.layout())) {
            try {
                List<Map<String, Object>> parsed = payloadAdapter.listFromJson(diagram.layout());
                if (parsed != null) {
                    for (Map<String, Object> map : parsed) {
                        if (map != null) {
                            diagrams.add(map);
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // layout 不是标准 diagram 列表时回退 nodes/edges。
            }
        }
        if (diagrams.isEmpty()) {
            Map<String, Object> synthetic = new LinkedHashMap<>();
            List<Object> nodes = new ArrayList<>();
            if (diagram.nodes() != null) {
                for (String node : diagram.nodes()) {
                    if (!blank(node)) {
                        nodes.add(Map.of("id", node.trim()));
                    }
                }
            }
            synthetic.put("nodes", nodes);
            synthetic.put("edges", diagram.edges() == null ? List.of() : diagram.edges());
            synthetic.put("relNodes", List.of());
            diagrams.add(synthetic);
        }
        return new AnnotationContent(
                base == null ? List.of() : base.pieces(),
                base == null ? List.of() : base.segments(),
                base == null ? List.of() : base.relations(),
                diagrams);
    }

    private DecisionStats buildDecisionStats(List<AdjudicationRecord> decisions) {
        if (decisions == null || decisions.isEmpty()) {
            return new DecisionStats(0, List.of(), List.of());
        }
        Map<String, Integer> methods = new LinkedHashMap<>();
        Map<String, Integer> outcomes = new LinkedHashMap<>();
        int count = 0;
        for (AdjudicationRecord decision : decisions) {
            if (decision == null) {
                continue;
            }
            count++;
            String method = blank(decision.method()) ? "未注明" : decision.method().trim();
            String outcome = blank(decision.result()) ? "未注明" : decision.result().trim();
            methods.merge(method, 1, Integer::sum);
            outcomes.merge(outcome, 1, Integer::sum);
        }
        return new DecisionStats(count, toLabelCounts(methods), toLabelCounts(outcomes));
    }

    private static List<LabelCount> toLabelCounts(Map<String, Integer> counts) {
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> new LabelCount(entry.getKey(), entry.getValue()))
                .toList();
    }

    private QualityMetrics buildQualityMetrics(
            List<AnnotationTask> scopedTasks, DiagramLookup diagramLookup,
            List<RoundContext> roundContexts) {
        int diagramReviewCount = 0;
        int diagramReturnedCount = 0;
        int expertQuestionCount = 0;
        int pendingExpertQuestionCount = 0;
        Set<String> finalVersionKeys = new LinkedHashSet<>();
        Set<String> diagramIds = new LinkedHashSet<>();
        if (diagramLookup != null) {
            diagramIds.addAll(diagramLookup.diagramIds());
        }
        Set<String> seenQuestionTasks = new HashSet<>();
        for (AnnotationTask task : safe(scopedTasks)) {
            String taskId = task.taskId();
            if (!blank(taskId) && seenQuestionTasks.add(taskId)) {
                try {
                    List<ExpertQuestion> questions = safe(
                            adjudicationRepository.findExpertQuestionsByTask(taskId, null));
                    expertQuestionCount += questions.size();
                    pendingExpertQuestionCount += (int) questions.stream()
                            .filter(question -> question != null
                                    && question.status() == QuestionStatus.PENDING)
                            .count();
                } catch (RuntimeException ignored) {
                    // 专家问题查询失败保持 0。
                }
            }
            for (String documentId : taskDocumentIds(task)) {
                try {
                    List<DiagramReview> reviews = safe(
                            adjudicationRepository.findDiagramReviews(taskId, documentId));
                    diagramReviewCount += reviews.size();
                    diagramReturnedCount += (int) reviews.stream()
                            .filter(review -> review != null
                                    && isDiagramReviewReturned(review.result()))
                            .count();
                } catch (RuntimeException ignored) {
                    // 图示审查查询失败保持 0。
                }
                try {
                    Optional<FinalVersion> finalVersion = adjudicationRepository
                            .findFinalVersion(taskId, documentId);
                    if (finalVersion == null) {
                        finalVersion = Optional.empty();
                    }
                    if (finalVersion.isEmpty()) {
                        Optional<FinalVersion> typed = adjudicationRepository
                                .findFinalVersion(taskId, documentId, VersionType.FINAL);
                        if (typed != null) {
                            finalVersion = typed;
                        }
                    }
                    if (finalVersion != null && finalVersion.isPresent()) {
                        registerFinalVersion(finalVersion.get(), "task:" + taskId + ":" + documentId,
                                finalVersionKeys, diagramIds);
                    }
                } catch (RuntimeException ignored) {
                    // 最终版本查询失败保持 0。
                }
            }
        }
        if (roundContexts != null) {
            Set<String> seenRounds = new HashSet<>();
            for (RoundContext context : roundContexts) {
                if (context == null || context.round() == null
                        || blank(context.round().roundId())
                        || !seenRounds.add(context.round().roundId())) {
                    continue;
                }
                try {
                    Optional<FinalVersion> byRound = adjudicationRepository
                            .findFinalVersionByRound(context.round().roundId(), VersionType.FINAL);
                    if (byRound != null && byRound.isPresent()) {
                        registerFinalVersion(byRound.get(), "round:" + context.round().roundId(),
                                finalVersionKeys, diagramIds);
                    }
                } catch (RuntimeException ignored) {
                    // 按轮次最终版本查询失败保持 0。
                }
            }
        }
        return new QualityMetrics(diagramReviewCount, diagramReturnedCount,
                expertQuestionCount, pendingExpertQuestionCount, finalVersionKeys.size(),
                diagramIds.size());
    }

    private static void registerFinalVersion(
            FinalVersion version, String fallbackKey,
            Set<String> finalVersionKeys, Set<String> diagramIds) {
        if (version == null) {
            return;
        }
        String versionId = blank(version.finalVersionId()) ? fallbackKey
                : version.finalVersionId().trim();
        finalVersionKeys.add(versionId);
        if (!blank(version.diagramId())) {
            diagramIds.add(version.diagramId().trim());
        }
    }

    private static boolean isDiagramReviewReturned(String result) {
        if (blank(result)) {
            return false;
        }
        String value = result.trim().toLowerCase(Locale.ROOT);
        return value.contains("不通过") || value.contains("未通过") || value.contains("退回")
                || value.contains("驳回") || value.contains("reject") || value.contains("return")
                || value.contains("fail");
    }

    private List<ModelUsage> buildModelUsage(List<AiRepository.AiMessageUsageRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        Map<String, ModelUsageAccumulator> aggregated = new LinkedHashMap<>();
        for (AiRepository.AiMessageUsageRow row : rows) {
            if (row == null || AiSuggestionKeys.normalizeAction(row.action()) == null) {
                continue;
            }
            String model = blank(row.model()) ? "未注明" : row.model().trim();
            String providerId = blank(row.providerId()) ? "" : row.providerId().trim();
            String key = model + "\u0000" + providerId;
            ModelUsageAccumulator accumulator = aggregated.computeIfAbsent(
                    key, ignored -> new ModelUsageAccumulator(model, providerId));
            accumulator.count++;
            long[] tokens = parseUsageTokens(row.usageJson());
            accumulator.promptTokens += tokens[0];
            accumulator.completionTokens += tokens[1];
            accumulator.totalTokens += tokens[2];
        }
        return aggregated.values().stream()
                .sorted(Comparator.comparingInt((ModelUsageAccumulator item) -> item.count).reversed()
                        .thenComparing(item -> item.model)
                        .thenComparing(item -> item.providerId))
                .map(item -> new ModelUsage(item.model, item.providerId, item.count,
                        item.promptTokens, item.completionTokens, item.totalTokens))
                .toList();
    }

    private static long[] parseUsageTokens(String usageJson) {
        if (blank(usageJson)) {
            return new long[] {0, 0, 0};
        }
        try {
            JsonNode root = USAGE_MAPPER.readTree(usageJson);
            if (root == null) {
                return new long[] {0, 0, 0};
            }
            JsonNode usage = root.has("usage") && root.get("usage").isObject()
                    ? root.get("usage") : root;
            long prompt = 0;
            long completion = 0;
            long total = 0;
            var fields = usage.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                JsonNode value = entry.getValue();
                if (value == null || !value.isNumber()) {
                    continue;
                }
                long number = Math.max(0L, value.asLong());
                String key = entry.getKey() == null ? ""
                        : entry.getKey().replace("_", "").replace("-", "")
                                .toLowerCase(Locale.ROOT);
                if (key.equals("prompttokens") || key.equals("prompttoken")
                        || key.equals("inputtokens") || key.equals("inputtoken")
                        || key.equals("prompt") || key.equals("input")) {
                    prompt = Math.max(prompt, number);
                } else if (key.equals("completiontokens") || key.equals("completiontoken")
                        || key.equals("outputtokens") || key.equals("outputtoken")
                        || key.equals("completion") || key.equals("output")) {
                    completion = Math.max(completion, number);
                } else if (key.equals("totaltokens") || key.equals("totaltoken")
                        || key.equals("total")) {
                    total = Math.max(total, number);
                }
            }
            if (total <= 0L && prompt + completion > 0L) {
                total = prompt + completion;
            }
            return new long[] {prompt, completion, total};
        } catch (Exception ignored) {
            return new long[] {0, 0, 0};
        }
    }

    private Map<String, SubmissionRecord> latestSubmissionByKey(List<SubmissionRecord> records) {
        Map<String, SubmissionRecord> latest = new LinkedHashMap<>();
        if (records == null) {
            return latest;
        }
        for (SubmissionRecord record : records) {
            if (record == null || record.task() == null || record.submission() == null
                    || record.round() == null || record.round().type() == null
                    || blank(record.submission().annotatorId())) {
                continue;
            }
            String key = batchBaseKey(record.task().taskId(), record.documentId(),
                    record.round().type().name(), record.submission().annotatorId());
            SubmissionRecord existing = latest.get(key);
            if (existing == null || isLaterSubmission(record, existing)) {
                latest.put(key, record);
            }
        }
        return latest;
    }

    private static boolean isLaterSubmission(SubmissionRecord left, SubmissionRecord right) {
        LocalDateTime leftAt = left.submission().submittedAt();
        LocalDateTime rightAt = right.submission().submittedAt();
        if (leftAt != null && rightAt == null) {
            return true;
        }
        if (leftAt == null && rightAt != null) {
            return false;
        }
        if (leftAt != null && rightAt != null && !leftAt.equals(rightAt)) {
            return leftAt.isAfter(rightAt);
        }
        String leftId = left.submission().submissionId() == null ? "" : left.submission().submissionId();
        String rightId = right.submission().submissionId() == null ? "" : right.submission().submissionId();
        return leftId.compareTo(rightId) > 0;
    }

    private static String batchBaseKey(
            String taskId, String documentId, String roundType, String accountId) {
        return (taskId == null ? "" : taskId.trim()) + "|"
                + (documentId == null ? "" : documentId.trim()) + "|"
                + (roundType == null ? "" : roundType.trim().toUpperCase(Locale.ROOT)) + "|"
                + (accountId == null ? "" : accountId.trim());
    }

    private static boolean isLaterBatch(AnnotationAiBatch left, AnnotationAiBatch right) {
        LocalDateTime leftAt = left.generatedAt();
        LocalDateTime rightAt = right.generatedAt();
        if (leftAt != null && rightAt == null) {
            return true;
        }
        if (leftAt == null && rightAt != null) {
            return false;
        }
        if (leftAt != null && rightAt != null && !leftAt.equals(rightAt)) {
            return leftAt.isAfter(rightAt);
        }
        String leftId = left.batchId() == null ? "" : left.batchId();
        String rightId = right.batchId() == null ? "" : right.batchId();
        return leftId.compareTo(rightId) > 0;
    }

    private static String normalizedBatchAction(AnnotationAiBatch batch) {
        String normalized = batch == null ? null : AiSuggestionKeys.normalizeAction(batch.action());
        if (normalized != null) {
            return normalized;
        }
        String raw = batch == null || batch.action() == null ? "" : batch.action().trim();
        return raw.isEmpty() ? "OTHER" : raw.toUpperCase(Locale.ROOT);
    }

    private AiAdoption evaluateAdoption(
            List<AnnotationAiBatch> scopedBatches,
            List<AnnotationAiSuggestion> allSuggestions,
            List<AnnotationAiEvent> allEvents,
            Map<String, SubmissionRecord> latestSubmissions) {
        if (scopedBatches == null || scopedBatches.isEmpty()) {
            return new AiAdoption(false, "NONE", 0, 0, 0, 0, 0, 0, 0, 0, 0,
                    null, null, null, null, null, List.of(), ADOPTION_NOTE);
        }
        Set<String> batchIds = scopedBatches.stream()
                .map(AnnotationAiBatch::batchId)
                .filter(id -> !blank(id))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, List<AnnotationAiSuggestion>> suggestionsByBatch = new LinkedHashMap<>();
        Set<String> suggestionIds = new HashSet<>();
        for (AnnotationAiSuggestion suggestion : safe(allSuggestions)) {
            if (suggestion == null || !batchIds.contains(suggestion.batchId())) {
                continue;
            }
            suggestionsByBatch.computeIfAbsent(suggestion.batchId(), key -> new ArrayList<>())
                    .add(suggestion);
            if (!blank(suggestion.suggestionId())) {
                suggestionIds.add(suggestion.suggestionId());
            }
        }
        Map<String, List<AnnotationAiEvent>> eventsBySuggestion = new HashMap<>();
        for (AnnotationAiEvent event : safe(allEvents)) {
            if (event == null || blank(event.suggestionId())
                    || !suggestionIds.contains(event.suggestionId())) {
                continue;
            }
            eventsBySuggestion.computeIfAbsent(event.suggestionId(), key -> new ArrayList<>())
                    .add(event);
        }

        AdoptionCounts total = new AdoptionCounts();
        Map<String, AdoptionCounts> actionCounts = new LinkedHashMap<>();
        int generatedBatches = 0;
        int draftCount = 0;
        Map<String, AnnotationAiBatch> effectiveActive = new LinkedHashMap<>();
        for (AnnotationAiBatch batch : scopedBatches) {
            if (batch == null) {
                continue;
            }
            generatedBatches++;
            String action = normalizedBatchAction(batch);
            AdoptionCounts actionCounter = actionCounts.computeIfAbsent(
                    action, key -> new AdoptionCounts());
            int itemCount = Math.max(0, batch.itemCount());
            total.generatedCount += itemCount;
            actionCounter.generatedCount += itemCount;
            if (!"ACTIVE".equalsIgnoreCase(batch.status() == null ? "" : batch.status().trim())) {
                continue;
            }
            String baseKey = batchBaseKey(batch.taskId(), batch.documentId(),
                    batch.roundType(), batch.accountId());
            if (!latestSubmissions.containsKey(baseKey)) {
                draftCount += suggestionsByBatch.getOrDefault(
                        batch.batchId(), List.of()).size();
                continue;
            }
            String key = baseKey + "|" + action;
            AnnotationAiBatch current = effectiveActive.get(key);
            if (current == null || isLaterBatch(batch, current)) {
                effectiveActive.put(key, batch);
            }
        }

        List<AnnotationAiSuggestion> updates = new ArrayList<>();
        LocalDateTime evaluatedAt = LocalDateTime.now();
        for (AnnotationAiBatch batch : effectiveActive.values()) {
            String action = normalizedBatchAction(batch);
            AdoptionCounts actionCounter = actionCounts.computeIfAbsent(
                    action, key -> new AdoptionCounts());
            String baseKey = batchBaseKey(batch.taskId(), batch.documentId(),
                    batch.roundType(), batch.accountId());
            SubmissionRecord finalRecord = latestSubmissions.get(baseKey);
            if (finalRecord == null) {
                continue;
            }
            FinalData finalData = parseFinalData(finalRecord.content());
            List<AnnotationAiSuggestion> suggestions = suggestionsByBatch.getOrDefault(
                    batch.batchId(), List.of());
            for (AnnotationAiSuggestion suggestion : suggestions) {
                if (suggestion == null) {
                    continue;
                }
                total.activeCount++;
                actionCounter.activeCount++;
                List<AnnotationAiEvent> events = eventsBySuggestion.getOrDefault(
                        suggestion.suggestionId(), List.of());
                SuggestionOutcome outcome = classifySuggestion(
                        action, suggestion, events, finalData);
                boolean effectiveApplied = outcome.applied() && !outcome.removed();
                if (effectiveApplied) {
                    total.appliedCount++;
                    actionCounter.appliedCount++;
                }
                if ("FINAL_ADOPTED".equals(outcome.finalOutcome())) {
                    total.adoptedCount++;
                    actionCounter.adoptedCount++;
                } else if ("FINAL_MODIFIED".equals(outcome.finalOutcome())) {
                    total.modifiedCount++;
                    actionCounter.modifiedCount++;
                } else {
                    total.discardedCount++;
                    actionCounter.discardedCount++;
                }
                if (outcome.coincidentalMatch()) {
                    total.coincidentalMatchCount++;
                }
                if (suggestion.applied() != outcome.applied()
                        || suggestion.removed() != outcome.removed()
                        || !Objects.equals(suggestion.finalOutcome(), outcome.finalOutcome())
                        || suggestion.coincidentalMatch() != outcome.coincidentalMatch()
                        || !Objects.equals(suggestion.matchedSubmissionItem(),
                        outcome.matchedSubmissionItem())
                        || suggestion.evaluatedAt() == null) {
                    updates.add(new AnnotationAiSuggestion(
                            suggestion.suggestionId(),
                            suggestion.batchId(),
                            suggestion.action(),
                            suggestion.ordinal(),
                            suggestion.coreKey(),
                            suggestion.coreKeyVersion(),
                            suggestion.contentJson(),
                            outcome.applied(),
                            outcome.removed(),
                            outcome.finalOutcome(),
                            outcome.coincidentalMatch(),
                            outcome.matchedSubmissionItem(),
                            suggestion.createdAt(),
                            evaluatedAt));
                }
            }
        }
        if (!updates.isEmpty()) {
            try {
                aiRepository.updateAnnotationAiSuggestionOutcomes(updates);
            } catch (RuntimeException ignored) {
                // 回写失败不影响本次统计结果（以事件流与 suggestions 字段实时推导）。
            }
        }

        List<ActionAdoption> byAction = new ArrayList<>();
        LinkedHashSet<String> orderedActions = new LinkedHashSet<>(ADOPTION_ACTION_ORDER);
        orderedActions.addAll(actionCounts.keySet());
        for (String action : orderedActions) {
            AdoptionCounts counter = actionCounts.get(action);
            if (counter == null) {
                continue;
            }
            byAction.add(new ActionAdoption(
                    action,
                    aiActionLabel(action),
                    counter.generatedCount,
                    counter.activeCount,
                    counter.appliedCount,
                    counter.adoptedCount,
                    counter.modifiedCount,
                    counter.discardedCount,
                    percentOrNull(counter.adoptedCount, counter.activeCount),
                    percentOrNull(counter.modifiedCount, counter.activeCount),
                    percentOrNull(counter.adoptedCount + counter.modifiedCount,
                            counter.activeCount),
                    percentOrNull(counter.discardedCount, counter.activeCount)));
        }
        return new AiAdoption(
                true,
                "EVENT",
                generatedBatches,
                total.generatedCount,
                draftCount,
                total.activeCount,
                total.appliedCount,
                total.adoptedCount,
                total.modifiedCount,
                total.discardedCount,
                total.coincidentalMatchCount,
                percentOrNull(total.adoptedCount, total.activeCount),
                percentOrNull(total.modifiedCount, total.activeCount),
                percentOrNull(total.adoptedCount + total.modifiedCount, total.activeCount),
                percentOrNull(total.discardedCount, total.activeCount),
                percentOrNull(total.modifiedCount, total.adoptedCount + total.modifiedCount),
                List.copyOf(byAction),
                ADOPTION_NOTE);
    }

    private static Double percentOrNull(int numerator, int denominator) {
        if (denominator <= 0) {
            return null;
        }
        return round1(numerator * 100.0 / denominator);
    }

    private FinalData parseFinalData(AnnotationContent content) {
        List<CutKey> cuts = new ArrayList<>();
        Set<String> seenCuts = new HashSet<>();
        List<FinalElement> elements = new ArrayList<>();
        List<RelationKey> relations = new ArrayList<>();
        if (content == null) {
            return new FinalData(cuts, elements, relations);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        if (content.segments() != null) {
            for (Map<String, Object> row : content.segments()) {
                if (row != null) {
                    rows.add(row);
                }
            }
        }
        if (content.pieces() != null) {
            for (Map<String, Object> row : content.pieces()) {
                if (row != null) {
                    rows.add(row);
                }
            }
        }
        for (Map<String, Object> row : rows) {
            Long start = AiSuggestionKeys.longValue(row.get("start"));
            Long end = AiSuggestionKeys.longValue(row.get("end"));
            if (start != null && end != null && start >= 0 && end > start) {
                CutKey cut = new CutKey(start, end);
                if (seenCuts.add(cut.start() + ":" + cut.end())) {
                    cuts.add(cut);
                }
            }
            String type = AiSuggestionKeys.finalElementType(row);
            if (!type.isEmpty()) {
                Set<String> anchors = AiSuggestionKeys.finalElementAnchors(row);
                if (!anchors.isEmpty()) {
                    elements.add(new FinalElement(Set.copyOf(anchors), type));
                }
            }
        }
        if (content.relations() != null) {
            for (Map<String, Object> relation : content.relations()) {
                RelationKey key = AiSuggestionKeys.relationKey(relation, true);
                if (key != null) {
                    relations.add(key);
                }
            }
        }
        return new FinalData(cuts, elements, relations);
    }

    private SuggestionOutcome classifySuggestion(
            String action, AnnotationAiSuggestion suggestion,
            List<AnnotationAiEvent> events, FinalData finalData) {
        SuggestionState state = replaySuggestionState(suggestion, events);
        boolean effectiveApplied = state.applied() && !state.removed();
        if (ACTION_CUTTING.equals(action)) {
            CutKey key = AiSuggestionKeys.parseCutCore(suggestion.coreKey());
            if (key == null) {
                return new SuggestionOutcome("FINAL_DISCARDED",
                        state.applied(), state.removed(), false, null);
            }
            CutKey exact = null;
            CutKey intersecting = null;
            for (CutKey finalCut : finalData.cuts()) {
                if (key.exact(finalCut)) {
                    exact = finalCut;
                    break;
                }
                if (intersecting == null && key.intersects(finalCut)) {
                    intersecting = finalCut;
                }
            }
            String exactMatched = exact == null ? null
                    : "CUT|" + exact.start() + ":" + exact.end();
            String intersectingMatched = intersecting == null ? null
                    : "CUT|" + intersecting.start() + ":" + intersecting.end();
            if (!effectiveApplied) {
                return new SuggestionOutcome("FINAL_DISCARDED",
                        state.applied(), state.removed(), exact != null, exactMatched);
            }
            if (exact != null) {
                return new SuggestionOutcome("FINAL_ADOPTED",
                        state.applied(), state.removed(), false, exactMatched);
            }
            if (intersecting != null) {
                return new SuggestionOutcome("FINAL_MODIFIED",
                        state.applied(), state.removed(), false, intersectingMatched);
            }
            return new SuggestionOutcome("FINAL_DISCARDED",
                    state.applied(), state.removed(), false, null);
        }
        if (ACTION_ELEMENT.equals(action)) {
            ElementKey key = AiSuggestionKeys.parseElementCore(suggestion.coreKey());
            if (key == null) {
                return new SuggestionOutcome("FINAL_DISCARDED",
                        state.applied(), state.removed(), false, null);
            }
            String exactMatched = null;
            String modifiedMatched = null;
            boolean sameAnchorSameType = false;
            boolean sameAnchorDifferentType = false;
            for (FinalElement element : finalData.elements()) {
                if (!element.anchors().contains(key.anchor())) {
                    continue;
                }
                String candidateCore = AiSuggestionKeys.elementCoreKey(
                        key.anchor(), element.type());
                if (key.type().equals(element.type())) {
                    sameAnchorSameType = true;
                    if (exactMatched == null) {
                        exactMatched = candidateCore;
                    }
                } else {
                    sameAnchorDifferentType = true;
                    if (modifiedMatched == null) {
                        modifiedMatched = candidateCore;
                    }
                }
            }
            if (!effectiveApplied) {
                return new SuggestionOutcome("FINAL_DISCARDED",
                        state.applied(), state.removed(), sameAnchorSameType,
                        sameAnchorSameType ? exactMatched : null);
            }
            if (sameAnchorSameType) {
                return new SuggestionOutcome("FINAL_ADOPTED",
                        state.applied(), state.removed(), false, exactMatched);
            }
            if (sameAnchorDifferentType) {
                return new SuggestionOutcome("FINAL_MODIFIED",
                        state.applied(), state.removed(), false, modifiedMatched);
            }
            return new SuggestionOutcome("FINAL_DISCARDED",
                    state.applied(), state.removed(), false, null);
        }
        if (ACTION_RELATION.equals(action)) {
            RelationKey key = AiSuggestionKeys.parseRelationCore(suggestion.coreKey());
            if (key == null) {
                return new SuggestionOutcome("FINAL_DISCARDED",
                        state.applied(), state.removed(), false, null);
            }
            String keyCore = AiSuggestionKeys.relationCore(key);
            RelationKey exact = null;
            RelationKey modified = null;
            for (RelationKey relation : finalData.relations()) {
                String relationCore = AiSuggestionKeys.relationCore(relation);
                if (keyCore != null && keyCore.equals(relationCore)) {
                    exact = relation;
                    break;
                }
                boolean sameTypeSharingMember = key.type().equals(relation.type())
                        && key.sharesMember(relation);
                boolean sameMembersDifferentType = !key.type().equals(relation.type())
                        && key.sameMembers(relation);
                if (modified == null && (sameTypeSharingMember || sameMembersDifferentType)) {
                    modified = relation;
                }
            }
            String exactMatched = exact == null ? null : AiSuggestionKeys.relationCore(exact);
            String modifiedMatched = modified == null ? null
                    : AiSuggestionKeys.relationCore(modified);
            if (!effectiveApplied) {
                return new SuggestionOutcome("FINAL_DISCARDED",
                        state.applied(), state.removed(), exact != null, exactMatched);
            }
            if (exact != null) {
                return new SuggestionOutcome("FINAL_ADOPTED",
                        state.applied(), state.removed(), false, exactMatched);
            }
            if (modified != null) {
                return new SuggestionOutcome("FINAL_MODIFIED",
                        state.applied(), state.removed(), false, modifiedMatched);
            }
            return new SuggestionOutcome("FINAL_DISCARDED",
                    state.applied(), state.removed(), false, null);
        }
        return new SuggestionOutcome("FINAL_DISCARDED",
                state.applied(), state.removed(), false, null);
    }

    private static SuggestionState replaySuggestionState(
            AnnotationAiSuggestion suggestion, List<AnnotationAiEvent> events) {
        boolean applied = suggestion != null && suggestion.applied();
        boolean removed = suggestion != null && suggestion.removed();
        if (events == null || events.isEmpty()) {
            return new SuggestionState(applied, removed);
        }
        List<AnnotationAiEvent> sorted = new ArrayList<>(events);
        sorted.sort(Comparator
                .comparing((AnnotationAiEvent event) -> event == null ? null : event.createdAt(),
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(event -> event == null || event.eventId() == null
                        ? "" : event.eventId()));
        for (AnnotationAiEvent event : sorted) {
            if (event == null || event.eventType() == null) {
                continue;
            }
            String type = event.eventType().trim().toUpperCase(Locale.ROOT);
            if ("APPLIED".equals(type)) {
                applied = true;
                removed = false;
            } else if ("REJECTED".equals(type) || "REMOVED".equals(type)) {
                removed = true;
            }
        }
        return new SuggestionState(applied, removed);
    }

    // =====================================================================
    // 鉴权与通用工具
    // =====================================================================

    private Auth authenticateTeacher(String credential, String classId) {
        Auth auth = authenticateBasic(credential);
        if (auth.error() != null) {
            return auth;
        }
        if (auth.user().identity() != IdentityType.TEACHER
                || !identityRule.hasRole(auth.account(), IdentityType.TEACHER)) {
            return new Auth(auth.user(), auth.account(), "只有教师可以访问教学功能");
        }
        DataScope scope = identityRule.resolveScope(auth.user(), null, blank(classId) ? null : classId);
        if (scope != DataScope.OWN_CLASS) {
            return new Auth(auth.user(), auth.account(), "当前身份不能访问这个班级");
        }
        return auth;
    }

    private Auth authenticateAnyRole(String credential, Set<IdentityType> allowed, String forbidden) {
        Auth auth = authenticateBasic(credential);
        if (auth.error() != null) {
            return auth;
        }
        IdentityType identity = auth.user().identity();
        if (identity == null || !allowed.contains(identity)
                || !identityRule.hasRole(auth.account(), identity)) {
            return new Auth(auth.user(), auth.account(), forbidden);
        }
        return auth;
    }

    private Auth authenticateBasic(String credential) {
        LoginUser user = sessionRepository.findByCredential(credential).orElse(null);
        if (user == null) {
            return new Auth(null, null, "登录已失效，请重新登录");
        }
        Account account = accountRepository.findById(user.accountId()).orElse(null);
        if (account == null) {
            return new Auth(user, null, "账号不存在");
        }
        if (!identityRule.isEnabled(account)) {
            return new Auth(user, account, "账号已停用，请联系管理员");
        }
        return new Auth(user, account, null);
    }

    private String firstClassId(String teacherId) {
        return safe(teachingAdminRepository.findClasses(null, teacherId, 1, MAX_FETCH).records()).stream()
                .map(TeachingClass::classId)
                .filter(id -> !blank(id))
                .findFirst().orElse(null);
    }

    private Map<String, Account> loadAccounts(Collection<String> ids) {
        List<String> clean = ids == null ? List.of() : ids.stream()
                .filter(id -> !blank(id)).distinct().toList();
        if (clean.isEmpty()) {
            return Map.of();
        }
        try {
            Map<String, Account> loaded = accountRepository.findByIds(clean);
            return loaded == null ? Map.of() : loaded;
        } catch (RuntimeException ignored) {
            Map<String, Account> loaded = new HashMap<>();
            for (String id : clean) {
                accountRepository.findById(id).ifPresent(account -> loaded.put(id, account));
            }
            return loaded;
        }
    }

    private static String accountName(String accountId, Map<String, Account> accounts) {
        if (blank(accountId)) {
            return "";
        }
        Account account = accounts == null ? null : accounts.get(accountId);
        if (account == null || blank(account.name())) {
            return accountId;
        }
        return account.name();
    }

    private static String taskName(AnnotationTask task) {
        return task == null || blank(task.name()) ? "未命名任务" : task.name();
    }

    private static String documentTitle(String documentId, Document document) {
        if (document != null && !blank(document.title())) {
            return document.title();
        }
        return blank(documentId) ? "" : documentId;
    }

    private static String documentText(Document document) {
        if (document == null) {
            return "";
        }
        if (!blank(document.content())) {
            return document.content();
        }
        return document.reasonText() == null ? "" : document.reasonText();
    }

    private static List<String> taskDocumentIds(AnnotationTask task) {
        if (task == null) {
            return List.of();
        }
        List<String> ids = task.documentIds() == null ? List.of() : task.documentIds();
        return ids.stream().filter(id -> !blank(id)).distinct().toList();
    }

    private static boolean isExcludedTask(AnnotationTask task) {
        if (task == null) {
            return true;
        }
        TaskStatus status = task.status();
        return status == null || status == TaskStatus.DRAFT || status == TaskStatus.WITHDRAWN;
    }

    private static boolean isOwnArbiterTask(AnnotationTask task, String accountId) {
        if (task == null || blank(accountId)) {
            return false;
        }
        return accountId.equals(task.arbiterId())
                || accountId.equals(task.effectiveFinalReviewerId());
    }

    private static String submissionKey(Submission submission, TaskRound round, String documentId) {
        if (submission == null) {
            return null;
        }
        if (!blank(submission.submissionId())) {
            return submission.submissionId();
        }
        String annotatorId = submission.annotatorId() == null ? "" : submission.annotatorId();
        String roundId = round == null || round.roundId() == null ? "" : round.roundId();
        return roundId + "|" + documentId + "|" + annotatorId;
    }

    private static String roundLabel(TaskRound round) {
        if (round == null || round.type() == null) {
            return "标注轮";
        }
        return round.type() == RoundType.CUTTING ? "切分轮" : "结构化轮";
    }

    private static double clampScore(double score) {
        if (Double.isNaN(score)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(100.0, score));
    }

    private static double clampPercent(double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(100.0, value));
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static double mean(Collection<Double> values) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        double sum = 0.0;
        int count = 0;
        for (Double value : values) {
            if (value != null) {
                sum += value;
                count++;
            }
        }
        return count == 0 ? 0.0 : sum / count;
    }

    private static List<String> distinctNonBlank(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().filter(value -> !blank(value)).distinct().toList();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String stringOf(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static <T> List<T> safe(List<T> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream().filter(Objects::nonNull).toList();
    }

    private record Auth(LoginUser user, Account account, String error) {
    }

    private record RoundContext(AnnotationTask task, String documentId, TaskRound round) {
    }

    private record DiagramLookup(
            Map<String, Diagram> authoritative,
            Map<String, Diagram> annotatorDiagrams,
            Set<String> diagramIds
    ) {
        private Diagram diagramFor(String roundId, String annotatorId) {
            if (blank(roundId)) {
                return null;
            }
            if (!blank(annotatorId)) {
                Diagram own = annotatorDiagrams.get(roundId + "|" + annotatorId);
                if (own != null) {
                    return own;
                }
            }
            return authoritative.get(roundId);
        }
    }

    private static final class ModelUsageAccumulator {
        private final String model;
        private final String providerId;
        private int count;
        private long promptTokens;
        private long completionTokens;
        private long totalTokens;

        private ModelUsageAccumulator(String model, String providerId) {
            this.model = model;
            this.providerId = providerId;
        }
    }

    private static final class AdoptionCounts {
        private int generatedCount;
        private int activeCount;
        private int appliedCount;
        private int adoptedCount;
        private int modifiedCount;
        private int discardedCount;
        private int coincidentalMatchCount;
    }

    private record SuggestionState(boolean applied, boolean removed) {
    }

    private record SuggestionOutcome(
            String finalOutcome,
            boolean applied,
            boolean removed,
            boolean coincidentalMatch,
            String matchedSubmissionItem
    ) {
    }

    private record FinalElement(Set<String> anchors, String type) {
    }

    private record FinalData(
            List<CutKey> cuts,
            List<FinalElement> elements,
            List<RelationKey> relations
    ) {
    }

    private record AnswerInfo(AnswerRecord answer, Exercise exercise, List<AnswerItem> items) {
    }

    private static final class StudentData {
        private final String studentId;
        private final String name;
        private final List<AnswerInfo> answers = new ArrayList<>();
        private final Set<String> completedExerciseIds = new LinkedHashSet<>();
        private final Map<String, Double> bestScoreByExercise = new LinkedHashMap<>();
        private final Map<String, List<Double>> questionScores = new LinkedHashMap<>();
        private final Set<String> attemptedQuestions = new HashSet<>();
        private long answerDurationSeconds;
        private boolean graded;
        private boolean pending;
        private boolean submitted;

        private StudentData(String studentId, String name) {
            this.studentId = studentId;
            this.name = name;
        }
    }

    private static final class BktState {
        private static final double PRIOR = 0.5;
        private static final double GUESS = 0.2;
        private static final double SLIP = 0.1;
        private static final double TRANSIT = 0.15;

        private double p = PRIOR;
        private int attempts;

        /**
         * 连续观测 BKT：把 0-100 得分视为正确概率的连续观测，
         * 先贝叶斯更新“已掌握”后验，再按 TRANSIT 做学习迁移。
         */
        private void observe(double score0100) {
            double correct = clamp01(score0100 / 100.0);
            double pKnown = p * (correct * (1.0 - SLIP) + (1.0 - correct) * SLIP);
            double pUnknown = (1.0 - p) * (correct * GUESS + (1.0 - correct) * (1.0 - GUESS));
            double total = pKnown + pUnknown;
            double posterior = total <= 0.0 ? p : pKnown / total;
            p = posterior + (1.0 - posterior) * TRANSIT;
            attempts++;
        }
    }

    private record PointMasteryRef(String pointId, String pointName, double mastery) {
    }

    private static final class QuestionStat {
        private final Map<String, Double> studentAverages = new LinkedHashMap<>();
        private double scoreSum;
        private int scoreCount;

        private double averageScore() {
            return scoreCount == 0 ? 0.0 : scoreSum / scoreCount;
        }
    }

    private record Peer(String studentId, double similarity) {
    }

    private record ScoredRecommendation(
            double score,
            Recommendation view,
            List<String> pointIds
    ) {
    }

    private record RelationInfo(
            String memberKey,
            String type,
            String signature,
            List<String> members
    ) {
    }

    private record SubmissionRecord(
            AnnotationTask task,
            TaskRound round,
            Submission submission,
            AnnotationContent content,
            String documentId,
            String documentTitle,
            String documentText
    ) {
    }

    private record SubmissionGraph(
            int nodes,
            int relations,
            int edges,
            int isolated,
            int chainDepth,
            double density
    ) {
    }

    private static final class StageAccumulator {
        private double sum;
        private int count;
        private int conflicts;

        private void add(double value, int conflicts) {
            sum += value;
            count++;
            this.conflicts += conflicts;
        }

        private void addConflict(int count) {
            this.conflicts += Math.max(0, count);
        }
    }

    private static final class TaskMetrics {
        private int submissionCount;
        private int conflicts;
        private int resolvedConflicts;
        private int elementConflicts;
        private int relationConflicts;
        private int diagramConflicts;
        private final List<Double> agreementSamples = new ArrayList<>();
    }

    private static final class ProfileAccumulator {
        private int submissionCount;
        private int aiActionCount;
        private int relationCount;
        private final List<Double> pairScores = new ArrayList<>();
    }
}
