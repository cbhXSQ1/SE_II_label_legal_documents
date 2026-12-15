package com.seii.legal.function.service;

import com.fasterxml.jackson.core.JsonProcessingException;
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
import com.seii.legal.data.entity.TeacherFeedback;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.Exercise;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.LearningRecord;
import com.seii.legal.data.entity.LearningStat;
import com.seii.legal.data.entity.PointScoreRow;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.entity.QuestionVersion;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.data.repository.TeachingRepository;
import com.seii.legal.function.dto.student.AnswerDetailView;
import com.seii.legal.function.dto.student.AnswerItemView;
import com.seii.legal.function.dto.student.DifferenceItemView;
import com.seii.legal.function.dto.teacher.AnswerPublishCommand;
import com.seii.legal.function.dto.teacher.ClassLearningView;
import com.seii.legal.function.dto.teacher.ExerciseCommand;
import com.seii.legal.function.dto.teacher.ExerciseWithdrawCommand;
import com.seii.legal.function.dto.teacher.FeedbackCommand;
import com.seii.legal.function.dto.teacher.IdResult;
import com.seii.legal.function.dto.teacher.KnowledgePointCommand;
import com.seii.legal.function.dto.teacher.MaterialCommand;
import com.seii.legal.function.dto.teacher.MaterialStatusCommand;
import com.seii.legal.function.dto.teacher.PointDeleteCommand;
import com.seii.legal.function.dto.teacher.QuestionCommand;
import com.seii.legal.function.dto.teacher.QuestionDeleteCommand;
import com.seii.legal.function.dto.teacher.QuestionResult;
import com.seii.legal.function.dto.teacher.QuestionUsageView;
import com.seii.legal.function.dto.teacher.ScoreCommand;
import com.seii.legal.function.dto.teacher.ScoreItem;
import com.seii.legal.function.dto.teacher.StudentLearningView;
import com.seii.legal.function.dto.teacher.TargetedPointView;
import com.seii.legal.function.dto.teacher.TargetedView;
import com.seii.legal.function.dto.teacher.TeacherAnswerItem;
import com.seii.legal.function.dto.teacher.TeacherExerciseView;
import com.seii.legal.function.dto.teacher.TeacherMaterialView;
import com.seii.legal.function.dto.teacher.ThresholdCommand;
import com.seii.legal.function.dto.teacher.WeakPointView;
import com.seii.legal.function.support.DocumentUsagePolicy;
import com.seii.legal.function.support.FileUploadValidator;
import com.seii.legal.function.support.FunctionHelpers;
import com.seii.legal.function.support.TeachingStatus;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.notification.NotificationService;
import com.seii.legal.rule.teaching.TeachingRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TeacherAppService {

    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 20;
    private static final int DEFAULT_THRESHOLD = 60;
    private static final int MAX_SIZE = 10000;
    private static final String PUBLISHED = "已发布";
    private static final String DRAFT = "DRAFT";

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final IdentityRule identityRule;
    private final TeachingRepository teachingRepository;
    private final GuideRepository guideRepository;
    private final FileRepository fileRepository;
    private final TeachingAdminRepository teachingAdminRepository;
    private final TeachingRule teachingRule;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;
    private final DocumentUsagePolicy documentUsage;

    public TeacherAppService(SessionRepository sessionRepository,
                             AccountRepository accountRepository,
                             IdentityRule identityRule,
                             TeachingRepository teachingRepository,
                             GuideRepository guideRepository,
                             FileRepository fileRepository,
                             TeachingAdminRepository teachingAdminRepository,
                             TeachingRule teachingRule,
                             NotificationService notificationService,
                             ObjectMapper objectMapper,
                             DocumentUsagePolicy documentUsage) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.identityRule = identityRule;
        this.teachingRepository = teachingRepository;
        this.guideRepository = guideRepository;
        this.fileRepository = fileRepository;
        this.teachingAdminRepository = teachingAdminRepository;
        this.teachingRule = teachingRule;
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
        this.documentUsage = documentUsage;
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<KnowledgePoint>> points(String credential, String category, int page, int size) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        return AppResult.ok(teachingRepository.findKnowledgePoints(auth.accountId(), blankToNull(category),
                normalizePage(page), normalizeSize(size)));
    }

    @Transactional(readOnly = true)
    public AppResult<List<TeachingClass>> classes(String credential) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        return AppResult.ok(teachingAdminRepository.findClasses(null, auth.accountId(), 1, MAX_SIZE).records());
    }

    @Transactional
    public AppResult<IdResult> savePoint(String credential, KnowledgePointCommand command) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        KnowledgePoint existing = null;
        if (!blank(command.id())) {
            existing = teachingRepository.findKnowledgePoint(command.id()).orElse(null);
            if (existing == null) {
                return AppResult.fail("知识点不存在");
            }
            if (!auth.accountId().equals(existing.teacherId())) {
                return AppResult.fail("只能修改自己的知识点");
            }
        }
        String name = command.name() == null ? "" : command.name().trim();
        if (name.isEmpty()) {
            return AppResult.fail("知识点名称不能为空");
        }
        KnowledgePoint current = existing;
        List<KnowledgePoint> points = teachingRepository
                .findKnowledgePoints(auth.accountId(), null, 1, MAX_SIZE).records().stream()
                .filter(p -> current == null || !p.pointId().equals(current.pointId()))
                .collect(Collectors.toList());
        if (!teachingRule.uniquePointName(name, points)) {
            return AppResult.fail("知识点名称已经存在");
        }
        LocalDateTime now = LocalDateTime.now();
        KnowledgePoint point = new KnowledgePoint(
                command.id(),
                name,
                command.description(),
                existing == null ? null : existing.parentId(),
                command.category(),
                auth.accountId(),
                existing == null ? now : existing.createdAt(),
                command.difficulty() != null
                        ? command.difficulty()
                        : existing == null ? null : existing.difficulty());
        return AppResult.ok(new IdResult(teachingRepository.saveKnowledgePoint(point)));
    }

    @Transactional
    public AppResult<Void> deletePoint(String credential, PointDeleteCommand command) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        KnowledgePoint point = teachingRepository.findKnowledgePoint(command.id()).orElse(null);
        if (point == null) {
            return AppResult.fail("知识点不存在");
        }
        if (!auth.accountId().equals(point.teacherId())) {
            return AppResult.fail("只能修改自己的知识点");
        }
        teachingRepository.deleteKnowledgePoint(command.id());
        return AppResult.ok(null);
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<TeacherMaterialView>> materials(String credential, String status, int page, int size) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        List<PageResult<TeacherMaterialView>> pages = teacherClassIds(auth.accountId()).stream()
                .map(classId -> teachingRepository.findMaterials(classId, blankToNull(status), 1, MAX_SIZE))
                .map(this::toMaterialViews)
                .collect(Collectors.toList());
        return AppResult.ok(merge(pages, normalizePage(page), normalizeSize(size)));
    }

    private PageResult<TeacherMaterialView> toMaterialViews(PageResult<LearningMaterial> page) {
        Map<String, com.seii.legal.data.entity.StoredFileMeta> files =
                fileRepository.findMetaByIds(page.records().stream()
                        .map(LearningMaterial::fileId)
                        .filter(id -> id != null && !id.isBlank())
                        .toList());
        List<TeacherMaterialView> views = page.records().stream()
                .map(material -> toMaterialView(material, files))
                .collect(Collectors.toList());
        return new PageResult<>(views, page.total(), page.page(), page.size());
    }

    private TeacherMaterialView toMaterialView(
            LearningMaterial material,
            Map<String, com.seii.legal.data.entity.StoredFileMeta> files) {
        var file = blank(material.fileId()) ? null : files.get(material.fileId());
        TeachingStatus.Status status = TeachingStatus.material(material.status());
        return new TeacherMaterialView(
                material.materialId(),
                material.title(),
                material.type(),
                material.guideVersion(),
                material.classId(),
                material.status(),
                status.code(),
                status.label(),
                material.pointIds() == null ? List.of() : material.pointIds(),
                material.content(),
                material.fileId(),
                file == null ? null : file.fileName(),
                file == null ? null : file.format(),
                material.publishedAt(),
                material.createdAt());
    }

    @Transactional
    public AppResult<IdResult> saveMaterial(String credential, MaterialCommand command) {
        Auth auth = authenticate(credential, command.classId());
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        LearningMaterial existing = null;
        if (!blank(command.id())) {
            existing = teachingRepository.findMaterial(command.id()).orElse(null);
            if (existing == null) {
                return AppResult.fail("学习材料不存在");
            }
            if (!auth.accountId().equals(existing.createdBy())) {
                return AppResult.fail("只能修改自己的学习材料");
            }
        }
        if (!blank(command.fileId())) {
            StoredFile stored = fileRepository.find(command.fileId()).orElse(null);
            if (stored == null) {
                return AppResult.fail("文件不存在");
            }
            if (stored.uploaderId() != null
                    && !auth.accountId().equals(stored.uploaderId())) {
                return AppResult.fail("只能使用自己上传的文件");
            }
            String invalid = FileUploadValidator.validateMaterial(
                    stored.fileName(), stored.format(), stored.content());
            if (invalid != null) {
                return AppResult.fail(invalid);
            }
        }
        String classId = !blank(command.classId()) ? command.classId()
                : existing != null ? existing.classId() : resolveClassId(auth.accountId(), null);
        if (blank(classId)) {
            return AppResult.fail("请先选择自己负责的班级");
        }
        if (!ownsClass(auth.accountId(), classId)) {
            return AppResult.fail("只能操作自己班级的学习材料");
        }
        LocalDateTime now = LocalDateTime.now();
        boolean publish = Boolean.TRUE.equals(command.publish());
        String status = publish ? "已发布" : existing == null ? "草稿" : existing.status();
        String type = command.type() != null
                ? command.type() : existing == null ? null : existing.type();
        String guideVersion = command.guideVersion() != null
                ? command.guideVersion() : existing == null ? null : existing.guideVersion();
        LocalDateTime publishedAt = publish
                ? now : existing == null ? null : existing.publishedAt();
        LearningMaterial material = new LearningMaterial(
                command.id(),
                command.title() != null ? command.title() : existing == null ? null : existing.title(),
                command.content() != null ? command.content() : existing == null ? null : existing.content(),
                command.pointIds() != null ? command.pointIds()
                        : existing == null ? List.of() : existing.pointIds(),
                // 未显式传入文件时保留原文件，避免保存后被清空。
                !blank(command.fileId()) ? command.fileId()
                        : existing == null ? null : existing.fileId(),
                classId,
                status,
                auth.accountId(),
                existing == null ? now : existing.createdAt(),
                type,
                guideVersion,
                publishedAt);
        if (publish) {
            List<String> missing = teachingRule.checkMaterialPublish(material, guideVersion,
                    classId);
            if (missing != null && !missing.isEmpty()) {
                return AppResult.fail("缺少发布条件：" + String.join("、", missing));
            }
        }
        String id = teachingRepository.saveMaterial(material);
        if (!blank(command.guideVersion())) {
            guideRepository.saveReference("MATERIAL", id, command.guideVersion());
        }
        return AppResult.ok(new IdResult(id));
    }

    @Transactional
    public AppResult<Void> updateMaterialStatus(String credential, MaterialStatusCommand command) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        LearningMaterial material = teachingRepository.findMaterial(command.id()).orElse(null);
        if (material == null) {
            return AppResult.fail("学习材料不存在");
        }
        if (!auth.accountId().equals(material.createdBy())) {
            return AppResult.fail("只能修改自己的学习材料");
        }
        teachingRepository.updateMaterialStatus(command.id(), command.status(), auth.accountId(), LocalDateTime.now());
        return AppResult.ok(null);
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<Question>> questions(String credential, String pointId, int page, int size) {
        return questions(credential, null, pointId, page, size);
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<Question>> questions(String credential, String classId, String pointId,
                                                     int page, int size) {
        Auth auth = authenticate(credential, classId);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        List<String> classIds;
        if (!blank(classId)) {
            String ownershipError = classOwnershipError(auth.accountId(), classId, "只能查看自己班级的题目");
            if (ownershipError != null) {
                return AppResult.fail(ownershipError);
            }
            classIds = List.of(classId);
        } else {
            classIds = teacherClassIds(auth.accountId());
        }
        List<PageResult<Question>> pages = classIds.stream()
                .map(id -> teachingRepository.findQuestions(id, blankToNull(pointId), 1, MAX_SIZE))
                .map(this::withoutDeletedQuestions)
                .collect(Collectors.toList());
        return AppResult.ok(merge(pages, normalizePage(page), normalizeSize(size)));
    }

    private PageResult<Question> withoutDeletedQuestions(PageResult<Question> page) {
        List<Question> visible = page.records().stream()
                .filter(question -> !"DELETED".equalsIgnoreCase(question.status()))
                .collect(Collectors.toList());
        return new PageResult<>(visible, page.total(), page.page(), page.size());
    }

    @Transactional
    public AppResult<QuestionResult> saveQuestion(String credential, QuestionCommand command) {
        Auth auth = authenticate(credential, command.classId());
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (blank(command.stem()) && blank(command.documentId())) {
            return AppResult.fail("请填写题干或选择裁判文书");
        }
        if (blank(command.difficulty())) {
            return AppResult.fail("请选择难度");
        }
        if (!SUPPORTED_QUESTION_TYPES.contains(
                command.type() == null ? "" : command.type().trim().toLowerCase(java.util.Locale.ROOT))) {
            return AppResult.fail("不支持的题型");
        }
        if (command.pointIds() == null || command.pointIds().isEmpty()) {
            return AppResult.fail("请至少关联一个知识点");
        }
        if (isChoiceType(command.type())) {
            long optionCount = command.options() == null ? 0L
                    : command.options().stream()
                            .filter(option -> option != null && !option.isBlank()).count();
            if (optionCount < 2) {
                return AppResult.fail("单选、多选题至少需要两个选项");
            }
        }
        if (isObjectiveType(command.type()) && blank(command.answer())) {
            return AppResult.fail("请填写正确答案");
        }
        if (isChoiceType(command.type()) && !validChoiceAnswer(
                command.type(), command.options(), command.answer())) {
            return AppResult.fail("正确答案必须来自选项，多选题请填写多个有效选项");
        }
        if (isObjectiveType(command.type()) && !isChoiceType(command.type())
                && !validJudgementAnswer(command.answer())) {
            return AppResult.fail("判断题答案只能是正确/错误");
        }
        Question existing = null;
        if (!blank(command.id())) {
            existing = teachingRepository.findQuestion(command.id()).orElse(null);
            if (existing == null) {
                return AppResult.fail("题目不存在");
            }
            if (!auth.accountId().equals(existing.teacherId())) {
                return AppResult.fail("只能修改自己的题目");
            }
        }
        String classId = !blank(command.classId()) ? command.classId()
                : existing != null ? existing.classId() : resolveClassId(auth.accountId(), null);
        if (blank(classId)) {
            return AppResult.fail("请先选择自己负责的班级");
        }
        if (!ownsClass(auth.accountId(), classId)) {
            return AppResult.fail("只能操作自己班级的题目");
        }
        if (!blank(command.documentId())) {
            String denied = documentUsage.teachingDocumentError(auth.accountId(), command.documentId());
            if (denied != null) {
                return AppResult.fail(denied);
            }
        }
        String standardJson = serializeStandard(command.standard());
        String guideVersion = blank(command.guideVersion())
                ? existing == null ? null : existing.guideVersion()
                : command.guideVersion();
        if (!blank(guideVersion) && guideRepository.findVersion(guideVersion.trim()).isEmpty()) {
            return AppResult.fail("所选指南版本不存在，请先在指南目录中导入");
        }
        Question base = existing == null
                ? new Question(null, classId, auth.accountId(), command.type(), command.stem(),
                        command.documentId(), command.difficulty(),
                        command.pointIds() == null ? List.of() : command.pointIds(), standardJson,
                        command.options() == null ? List.of() : command.options(), command.answer(),
                        guideVersion, 0, "PUBLISHED")
                : existing;
        LocalDateTime now = LocalDateTime.now();
        QuestionVersion versionInfo = new QuestionVersion(command.id(), base.version() + 1, standardJson,
                guideVersion, now);
        List<String> missing = teachingRule.checkQuestion(command.type(), versionInfo);
        if (missing != null && !missing.isEmpty()) {
            return AppResult.fail("题目缺少：" + String.join("、", missing));
        }
        int version = teachingRule.nextVersion(base);
        Question question = new Question(
                command.id(),
                classId,
                auth.accountId(),
                command.type(),
                command.stem(),
                command.documentId(),
                command.difficulty(),
                command.pointIds() == null ? List.of() : command.pointIds(),
                standardJson,
                command.options() == null ? List.of() : command.options(),
                command.answer(),
                guideVersion,
                version,
                existing == null ? "PUBLISHED" : existing.status());
        String id = teachingRepository.saveQuestion(question);
        return AppResult.ok(new QuestionResult(id, version, questionUsageCount(id, classId)));
    }

    /**
     * 题目被多少练习任务引用：修改/删除前提示影响范围，避免误删正在使用的题目。
     */
    @Transactional(readOnly = true)
    public AppResult<QuestionUsageView> questionUsage(String credential, String questionId) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (blank(questionId)) {
            return AppResult.fail("题目标识不能为空");
        }
        Question question = teachingRepository.findQuestion(questionId).orElse(null);
        if (question == null) {
            return AppResult.fail("题目不存在");
        }
        if (!auth.accountId().equals(question.teacherId())) {
            return AppResult.fail("只能查看自己的题目");
        }
        return AppResult.ok(questionUsage(question));
    }

    private QuestionUsageView questionUsage(Question question) {
        List<String> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        if (!blank(question.classId())) {
            for (Exercise exercise : teachingRepository.findExercises(
                    question.classId(), null, 1, MAX_SIZE).records()) {
                if (exercise.questionIds() != null
                        && exercise.questionIds().contains(question.questionId())) {
                    ids.add(exercise.exerciseId());
                    names.add(blank(exercise.name()) ? exercise.exerciseId() : exercise.name());
                }
            }
        }
        return QuestionUsageView.of(question.questionId(), ids, names);
    }

    private int questionUsageCount(String questionId, String classId) {
        if (blank(questionId) || blank(classId)) {
            return 0;
        }
        return (int) teachingRepository.findExercises(classId, null, 1, MAX_SIZE).records().stream()
                .filter(exercise -> exercise.questionIds() != null
                        && exercise.questionIds().contains(questionId))
                .count();
    }

    @Transactional
    public AppResult<QuestionUsageView> deleteQuestion(String credential, QuestionDeleteCommand command) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (command == null || blank(command.id())) {
            return AppResult.fail("题目标识不能为空");
        }
        Question existing = teachingRepository.findQuestion(command.id()).orElse(null);
        if (existing == null) {
            return AppResult.fail("题目不存在");
        }
        if (!auth.accountId().equals(existing.teacherId())) {
            return AppResult.fail("只能修改自己的题目");
        }
        // 删除前先统计引用，响应中返回“被 N 个练习任务使用”，前端可据此提示确认。
        QuestionUsageView usage = questionUsage(existing);
        // 删除题库项：只让题目不再出现在题库和新建练习中，已有练习继续引用原版本。
        LocalDateTime now = LocalDateTime.now();
        teachingRepository.removeQuestionFromBank(existing.questionId(), existing.teacherId(), now);
        // 题库、练习、历史作答都不再引用时，才物理清理题目与版本。
        teachingRepository.purgeQuestionIfUnreferenced(existing.questionId());
        return AppResult.ok(usage, List.of("查看题目列表"));
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<TeacherExerciseView>> exercises(String credential, String status, int page, int size) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        LocalDateTime current = LocalDateTime.now();
        List<PageResult<TeacherExerciseView>> pages = teacherClassIds(auth.accountId()).stream()
                .map(classId -> teachingRepository.findExercises(classId, blankToNull(status), 1, MAX_SIZE))
                .map(found -> {
                    List<TeacherExerciseView> views = found.records().stream()
                            .map(exercise -> toExerciseView(exercise, current))
                            .collect(Collectors.toList());
                    return new PageResult<>(views, views.size(), found.page(), found.size());
                })
                .collect(Collectors.toList());
        return AppResult.ok(merge(pages, normalizePage(page), normalizeSize(size)));
    }

    private TeacherExerciseView toExerciseView(Exercise exercise, LocalDateTime now) {
        TeachingStatus.Status status = TeachingStatus.exercise(exercise.status(), exercise.deadline(), now);
        return new TeacherExerciseView(
                exercise.exerciseId(),
                exercise.name(),
                exercise.description(),
                exercise.deadline(),
                exercise.allowRedo(),
                exercise.guideVersion(),
                exercise.classId(),
                exercise.questionIds() == null ? List.of() : exercise.questionIds(),
                exercise.status(),
                status.code(),
                status.label(),
                exercise.answersPublished(),
                exercise.publishedAt(),
                exercise.createdAt(),
                exercise.mode(),
                exercise.aiReviewEnabled(),
                exercise.aiReviewTiming());
    }

    @Transactional
    public AppResult<IdResult> saveExercise(String credential, ExerciseCommand command) {
        Auth auth = authenticate(credential, command.classId());
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        boolean publish = command.publish() == null || command.publish();
        Exercise existing = null;
        if (!blank(command.id())) {
            existing = teachingRepository.findExercise(command.id()).orElse(null);
            if (existing == null) {
                return AppResult.fail("练习任务不存在");
            }
            if (!auth.accountId().equals(existing.teacherId())) {
                return AppResult.fail("只能修改自己的练习任务");
            }
        }
        String classId = !blank(command.classId()) ? command.classId()
                : existing != null ? existing.classId() : resolveClassId(auth.accountId(), null);
        if (blank(classId)) {
            return AppResult.fail("请先选择自己负责的班级");
        }
        if (!ownsClass(auth.accountId(), classId)) {
            return AppResult.fail("只能操作自己班级的练习任务");
        }
        // 已发布练习再次保存时若未显式要求发布，必须保持已发布状态与截止时间不变。
        boolean alreadyPublished = existing != null && isPublished(existing.status());
        boolean keepPublished = alreadyPublished && !publish;
        List<String> questionIds = command.questionIds() != null
                ? command.questionIds()
                : existing == null ? List.of() : safeIds(existing.questionIds());
        if (questionIds == null) {
            questionIds = List.of();
        }
        if (new java.util.HashSet<>(questionIds).size() != questionIds.size()) {
            return AppResult.fail("题目不能重复");
        }
        if (alreadyPublished && !questionIds.equals(safeIds(existing.questionIds()))) {
            // 已发布练习的题目集合被作答记录引用；改题会让历史明细与统计断裂。
            return AppResult.fail("练习已发布，不能增删题目；请新建练习");
        }
        LocalDateTime deadline = keepPublished ? existing.deadline()
                : command.deadline() != null
                ? command.deadline() : existing == null ? null : existing.deadline();
        if (publish && !keepPublished) {
            if (questionIds.isEmpty()) {
                return AppResult.fail("请至少选择一道题目");
            }
            if (deadline == null || !deadline.isAfter(LocalDateTime.now())) {
                return AppResult.fail("截止时间必须晚于当前时间");
            }
        }
        if (!questionIds.isEmpty() && !blank(classId)) {
            String mismatched = firstForeignQuestion(classId, questionIds);
            if (mismatched != null) {
                return AppResult.fail("题目不属于目标班级：" + mismatched);
            }
        }
        LocalDateTime exerciseNow = LocalDateTime.now();
        String name = command.name() != null
                ? command.name() : existing == null ? null : existing.name();
        // 针对性练习：后端重新校验薄弱知识点，前端禁用按钮只是体验优化，不能作为唯一防线。
        if (publish && !keepPublished && Boolean.TRUE.equals(command.targeted())) {
            int threshold = blank(classId) ? DEFAULT_THRESHOLD
                    : teachingRepository.findWeakThreshold(classId).orElse(DEFAULT_THRESHOLD);
            List<String> pointIds = teachingRepository
                    .findKnowledgePoints(auth.accountId(), null, 1, MAX_SIZE).records().stream()
                    .map(KnowledgePoint::pointId).collect(Collectors.toList());
            if (weakBestScores(classId, pointIds, threshold).isEmpty()) {
                return AppResult.fail("本班暂无薄弱知识点，无法发布针对性练习");
            }
        }
        // 重复双击时不能静默复用旧任务：同名新请求可能改了截止时间/题目，复用会丢数据。
        if (existing == null) {
            String duplicated = recentDuplicateExercise(classId, name);
            if (duplicated != null) {
                return AppResult.fail("同名练习任务刚刚已创建，请刷新列表后编辑或修改名称");
            }
        }
        String description = command.description() != null
                ? command.description() : existing == null ? null : existing.description();
        boolean allowRedo = command.allowRedo() != null
                ? command.allowRedo() : existing != null && existing.allowRedo();
        String guideVersion = command.guideVersion() != null
                ? command.guideVersion() : existing == null ? null : existing.guideVersion();
        String status = keepPublished ? existing.status()
                : publish ? PUBLISHED
                : existing == null ? "草稿" : existing.status();
        LocalDateTime publishedAt = keepPublished ? existing.publishedAt()
                : publish
                ? (existing == null || existing.publishedAt() == null ? exerciseNow : existing.publishedAt())
                : existing == null ? null : existing.publishedAt();
        String mode = normalizeExerciseMode(command.mode() != null ? command.mode()
                : existing == null ? "HOMEWORK" : existing.mode());
        boolean aiReviewEnabled = command.aiReviewEnabled() != null
                ? command.aiReviewEnabled()
                : existing == null ? !"EXAM".equals(mode) : existing.aiReviewEnabled();
        String defaultTiming = switch (mode) {
            case "FREE_PRACTICE" -> "ALWAYS";
            case "EXAM" -> "AFTER_PUBLISH";
            default -> "AFTER_SUBMIT";
        };
        String aiReviewTiming = normalizeReviewTiming(command.aiReviewTiming() != null
                ? command.aiReviewTiming()
                : existing == null ? defaultTiming : existing.aiReviewTiming());
        Exercise exercise = new Exercise(
                command.id(),
                classId,
                auth.accountId(),
                name,
                questionIds,
                deadline,
                status,
                existing == null ? exerciseNow : existing.createdAt(),
                description,
                allowRedo,
                guideVersion,
                publishedAt,
                existing != null && existing.answersPublished(),
                mode,
                aiReviewEnabled,
                aiReviewTiming);
        String id = teachingRepository.saveExercise(exercise);
        if (!blank(command.guideVersion())) {
            guideRepository.saveReference("EXERCISE", id, command.guideVersion());
        }
        return AppResult.ok(new IdResult(id));
    }

    /**
     * 同名短时去重：双击发布时第二次请求会命中刚创建的任务，直接复用而不重复建任务。
     */
    private String recentDuplicateExercise(String classId, String name) {
        if (blank(classId) || blank(name)) {
            return null;
        }
        LocalDateTime since = LocalDateTime.now().minusSeconds(120);
        String target = name.trim();
        for (Exercise exercise : teachingRepository.findExercises(classId, null, 1, MAX_SIZE).records()) {
            if (exercise.name() == null || !target.equals(exercise.name().trim())) {
                continue;
            }
            if (exercise.createdAt() != null && !exercise.createdAt().isBefore(since)) {
                return exercise.exerciseId();
            }
        }
        return null;
    }

    private String firstForeignQuestion(String classId, List<String> questionIds) {
        Set<String> owned = teachingRepository.findQuestions(classId, null, 1, MAX_SIZE)
                .records().stream()
                .filter(question -> question != null
                        && !"DELETED".equalsIgnoreCase(question.status()))
                .map(Question::questionId)
                .collect(Collectors.toSet());
        for (String questionId : questionIds) {
            if (questionId == null || !owned.contains(questionId)) {
                return String.valueOf(questionId);
            }
        }
        return null;
    }

    private static String normalizeExerciseMode(String value) {
        String mode = value == null ? "HOMEWORK" : value.trim().toUpperCase();
        return switch (mode) {
            case "EXAM", "HOMEWORK", "FREE_PRACTICE" -> mode;
            default -> "HOMEWORK";
        };
    }

    private static String normalizeReviewTiming(String value) {
        String timing = value == null ? "AFTER_SUBMIT" : value.trim().toUpperCase();
        return switch (timing) {
            case "ALWAYS", "AFTER_SUBMIT", "AFTER_PUBLISH" -> timing;
            default -> "AFTER_SUBMIT";
        };
    }

    private static boolean isPublished(String status) {
        return PUBLISHED.equals(status) || "PUBLISHED".equalsIgnoreCase(status);
    }

    private static List<String> safeIds(List<String> ids) {
        return ids == null ? List.of() : ids;
    }

    @Transactional
    public AppResult<Void> withdrawExercise(String credential, ExerciseWithdrawCommand command) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (command == null || blank(command.exerciseId())) {
            return AppResult.fail("练习任务不能为空");
        }
        Exercise exercise = teachingRepository.findExercise(command.exerciseId()).orElse(null);
        if (exercise == null) {
            return AppResult.fail("练习任务不存在");
        }
        if (!auth.accountId().equals(exercise.teacherId())) {
            return AppResult.fail("只能修改自己的练习任务");
        }
        if (!isPublished(exercise.status())) {
            return AppResult.fail("只有已发布的练习可以撤回");
        }
        teachingRepository.updateExerciseStatus(command.exerciseId(), "已撤回",
                auth.accountId(), LocalDateTime.now());
        return AppResult.ok(null, List.of("查看练习列表"));
    }

    @Transactional
    public AppResult<Void> publishAnswers(String credential, AnswerPublishCommand command) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (command == null || blank(command.exerciseId())) {
            return AppResult.fail("练习任务不能为空");
        }
        if (command.published() == null) {
            return AppResult.fail("请选择答案发布状态");
        }
        Exercise exercise = teachingRepository.findExercise(command.exerciseId()).orElse(null);
        if (exercise == null) {
            return AppResult.fail("练习任务不存在");
        }
        if (!auth.accountId().equals(exercise.teacherId())) {
            return AppResult.fail("只能修改自己的练习任务");
        }
        teachingRepository.updateExerciseAnswersPublished(command.exerciseId(),
                command.published(), auth.accountId(), LocalDateTime.now());
        return AppResult.ok(null);
    }

    @Transactional(readOnly = true)
    public AppResult<ClassLearningView> classLearning(String credential, String classId, String studentId,
                                                      String pointId, String exerciseId) {
        Auth auth = authenticate(credential, classId);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (blank(classId)) {
            classId = teacherClassIds(auth.accountId()).stream().findFirst().orElse(null);
        }
        String ownershipError = classOwnershipError(auth.accountId(), classId, "只能查看自己班级的学习情况");
        if (ownershipError != null) {
            return AppResult.fail(ownershipError);
        }
        int threshold = teachingRepository.findWeakThreshold(classId).orElse(DEFAULT_THRESHOLD);
        List<LearningMaterial> materials = teachingRepository.findMaterials(classId, null, 1, MAX_SIZE)
                .records().stream()
                .filter(material -> PUBLISHED.equals(material.status())
                        || "PUBLISHED".equals(material.status()))
                .toList();
        List<Exercise> exercises = teachingRepository.findExercises(classId, null, 1, MAX_SIZE)
                .records().stream()
                .filter(exercise -> PUBLISHED.equals(exercise.status())
                        || "PUBLISHED".equals(exercise.status()))
                .toList();
        List<KnowledgePoint> allPoints = teachingRepository
                .findKnowledgePoints(auth.accountId(), null, 1, MAX_SIZE).records();
        Map<String, String> pointNames = new HashMap<>();
        for (KnowledgePoint point : allPoints) {
            pointNames.put(point.pointId(), point.name());
        }
        List<String> pointIds = blank(pointId)
                ? allPoints.stream().map(KnowledgePoint::pointId).toList()
                : List.of(pointId);
        List<StudentLearningView> students = new ArrayList<>();
        for (ClassMember member : teachingAdminRepository.findClassMembers(classId)) {
            if (!blank(studentId) && !studentId.equals(member.studentId())) {
                continue;
            }
            LearningStat stat = teachingRepository.findLearningStat(member.studentId(), classId,
                    blankToNull(pointId), blankToNull(exerciseId), null, null);
            if (stat == null) {
                stat = new LearningStat(0, 0, 0, "未开始");
            }
            long materialsCompleted = 0;
            long materialSeconds = 0;
            for (LearningMaterial material : materials) {
                LearningRecord record = teachingRepository.findLearningRecord(
                        member.studentId(), material.materialId()).orElse(null);
                if (record != null) {
                    materialsCompleted++;
                    materialSeconds += Math.max(0, record.durationSeconds());
                }
            }
            List<AnswerRecord> submittedAnswers = new ArrayList<>();
            long exercisesCompleted = 0;
            long answerSeconds = 0;
            for (Exercise exercise : exercises) {
                boolean completed = false;
                for (AnswerRecord answer : teachingRepository.findAnswers(
                        member.studentId(), exercise.exerciseId())) {
                    if (isSubmittedAnswer(answer)) {
                        completed = true;
                        submittedAnswers.add(answer);
                        answerSeconds += teachingRepository.findAnswerTiming(answer.answerId())
                                .map(AnswerTiming::durationSeconds).orElse(0L);
                    }
                }
                if (completed) {
                    exercisesCompleted++;
                }
            }
            int submittedCount = submittedAnswers.size();
            // 平均分按“每个练习取最好一次”再平均，避免重做把平均分越练越低。
            Map<String, Double> bestByExercise = new LinkedHashMap<>();
            for (AnswerRecord answer : submittedAnswers) {
                Double value = TeachingStatus.scoreOrNull(answer.score(), answer.status());
                if (value != null) {
                    bestByExercise.merge(answer.exerciseId(), value, Math::max);
                }
            }
            Double averageScore = bestByExercise.isEmpty() ? null
                    : TeachingStatus.round1(bestByExercise.values().stream()
                            .mapToDouble(Double::doubleValue).average().orElse(0));
            String name = accountRepository.findById(member.studentId())
                    .map(Account::name).orElse(member.studentId());
            WeakPointResolution weak = weakPoints(
                    member.studentId(), classId, blankToNull(exerciseId), pointId, pointIds,
                    stat, threshold, pointNames);
            students.add(new StudentLearningView(member.studentId(), name, stat.practiceCount(),
                    stat.practiceCount() > 0 ? stat.bestScore() : null,
                    stat.practiceCount() > 0 ? stat.latestScore() : null,
                    stat.completionStatus(), weak.names(), weak.details(),
                    (int) materialsCompleted, materials.size(),
                    (int) exercisesCompleted, exercises.size(),
                    submittedCount, averageScore,
                    answerSeconds, materialSeconds, answerSeconds + materialSeconds));
        }
        return AppResult.ok(new ClassLearningView(students, threshold));
    }

    private record WeakPointResolution(List<String> names, List<WeakPointView> details) {
    }

    /**
     * 薄弱知识点：只统计有作答记录的知识点，返回名称而不是 UUID，
     * 并把最好成绩一起返回给页面展示（未作答为 null）。
     */
    private WeakPointResolution weakPoints(
            String studentId,
            String classId,
            String exerciseId,
            String pointFilter,
            List<String> pointIds,
            LearningStat stat,
            int threshold,
            Map<String, String> pointNames) {
        if (!blank(pointFilter)) {
            List<PointScoreRow> pointRows = teachingRepository.findPointScoreRows(
                    studentId, classId, exerciseId, null, null).stream()
                    .filter(row -> pointFilter.equals(row.pointId()))
                    .toList();
            if (pointRows.isEmpty()) {
                // 历史作答可能没有逐题行；只有在这种情况下才回退到整卷分。
                if (stat.practiceCount() <= 0) {
                    return new WeakPointResolution(List.of(), List.of());
                }
                List<String> legacyWeak = teachingRule.weakPoints(new TeachingRule.KnowledgeStat(
                        List.of(pointFilter), List.of(stat.practiceCount()),
                        List.of(stat.bestScore()), List.of(stat.latestScore())), threshold);
                return toWeakResolution(legacyWeak, pointNames, Map.of(pointFilter, stat.bestScore()));
            }
            double best = pointRows.stream().mapToDouble(PointScoreRow::score).max().orElse(0);
            List<String> weakIds = teachingRule.weakPoints(new TeachingRule.KnowledgeStat(
                    List.of(pointFilter), List.of(distinctAnswers(pointRows)),
                    List.of(best), List.of(pointRows.get(pointRows.size() - 1).score())), threshold);
            return toWeakResolution(weakIds, pointNames, Map.of(pointFilter, best));
        }
        Map<String, List<PointScoreRow>> rowsByPoint = new LinkedHashMap<>();
        for (PointScoreRow row : teachingRepository.findPointScoreRows(
                studentId, classId, exerciseId, null, null)) {
            rowsByPoint.computeIfAbsent(row.pointId(), key -> new ArrayList<>()).add(row);
        }
        List<String> attempted = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        List<Double> bestScores = new ArrayList<>();
        List<Double> latestScores = new ArrayList<>();
        Map<String, Double> bestByPoint = new LinkedHashMap<>();
        for (String id : pointIds) {
            List<PointScoreRow> rows = rowsByPoint.getOrDefault(id, List.of());
            if (rows.isEmpty()) {
                continue;
            }
            double best = rows.stream().mapToDouble(PointScoreRow::score).max().orElse(0);
            attempted.add(id);
            counts.add(distinctAnswers(rows));
            bestScores.add(best);
            latestScores.add(rows.get(rows.size() - 1).score());
            bestByPoint.put(id, best);
        }
        if (attempted.isEmpty()) {
            return new WeakPointResolution(List.of(), List.of());
        }
        List<String> weakIds = teachingRule.weakPoints(new TeachingRule.KnowledgeStat(
                attempted, counts, bestScores, latestScores), threshold);
        return toWeakResolution(weakIds, pointNames, bestByPoint);
    }

    private static int distinctAnswers(List<PointScoreRow> rows) {
        return (int) rows.stream()
                .map(PointScoreRow::answerId)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .count();
    }

    private WeakPointResolution toWeakResolution(
            List<String> weakIds, Map<String, String> pointNames, Map<String, Double> bestByPoint) {
        List<String> names = new ArrayList<>();
        List<WeakPointView> details = new ArrayList<>();
        for (String id : weakIds) {
            String name = pointNames.getOrDefault(id, "未知知识点");
            Double best = bestByPoint.get(id);
            names.add(name);
            details.add(new WeakPointView(id, name, best));
        }
        return new WeakPointResolution(List.copyOf(names), List.copyOf(details));
    }

    @Transactional
    public AppResult<Void> saveThreshold(String credential, ThresholdCommand command) {
        Auth auth = authenticate(credential, command.classId());
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        String classId = resolveClassId(auth.accountId(), command.classId());
        String ownershipError = classOwnershipError(auth.accountId(), classId, "只能设置自己班级的薄弱阈值");
        if (ownershipError != null) {
            return AppResult.fail(ownershipError);
        }
        int threshold = command.threshold() == null ? DEFAULT_THRESHOLD : command.threshold();
        teachingRepository.saveWeakThreshold(classId, threshold);
        return AppResult.ok(null);
    }

    @Transactional(readOnly = true)
    public AppResult<TargetedView> targeted(String credential, String classId, String pointIds) {
        Auth auth = authenticate(credential, classId);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (blank(classId)) {
            classId = teacherClassIds(auth.accountId()).stream().findFirst().orElse(null);
        }
        String ownershipError = classOwnershipError(auth.accountId(), classId, "只能查看自己班级的针对性练习");
        if (ownershipError != null) {
            return AppResult.fail(ownershipError);
        }
        List<String> ids = splitIds(pointIds);
        if (ids.isEmpty()) {
            ids = teachingRepository.findKnowledgePoints(auth.accountId(), null, 1, MAX_SIZE).records()
                    .stream().map(KnowledgePoint::pointId).collect(Collectors.toList());
        }
        int threshold = teachingRepository.findWeakThreshold(classId).orElse(DEFAULT_THRESHOLD);
        String basis = "薄弱阈值 " + threshold + " 分：只统计有作答记录的知识点，最好成绩低于阈值即视为薄弱，按最好成绩从低到高推荐题目";
        if (ids.isEmpty()) {
            return AppResult.ok(new TargetedView(List.of(), List.of(), threshold, basis));
        }
        Map<String, Double> weak = weakBestScores(classId, ids, threshold);
        // 没有薄弱知识点时不再用整库题目兜底：页面应禁用发布，而不是推荐一批无关题目。
        List<Question> pool = teachingRepository.findQuestions(classId, null, 1, MAX_SIZE).records();
        List<Question> selected = weak.isEmpty() ? List.of()
                : teachingRule.targetedQuestions(new ArrayList<>(weak.keySet()), pool);
        Map<String, String> pointNames = new HashMap<>();
        for (KnowledgePoint point : teachingRepository.findKnowledgePoints(
                auth.accountId(), null, 1, MAX_SIZE).records()) {
            pointNames.put(point.pointId(), point.name());
        }
        List<TargetedPointView> points = weak.entrySet().stream()
                .map(entry -> new TargetedPointView(entry.getKey(),
                        entry.getValue(),
                        pointNames.getOrDefault(entry.getKey(), "未知知识点")))
                .sorted(Comparator.comparing(TargetedPointView::bestScore,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .collect(Collectors.toList());
        return AppResult.ok(new TargetedView(points, selected, threshold, basis));
    }

    /**
     * 计算薄弱知识点及其最好成绩：只统计有作答记录的知识点，
     * 避免把“未学”误报成“薄弱”。针对性练习发布与推荐共用同一口径。
     */
    private Map<String, Double> weakBestScores(String classId, List<String> pointIds, int threshold) {
        List<String> attempted = new ArrayList<>();
        List<Integer> practiceCounts = new ArrayList<>();
        List<Double> bestScores = new ArrayList<>();
        List<Double> recentScores = new ArrayList<>();
        // FR-LEARN-05/12：班级视图按每名学生的最好成绩取平均，而不是全班最高分。
        Map<String, Map<String, Double>> bestByStudent = new LinkedHashMap<>();
        Map<String, Map<String, Double>> latestByStudent = new LinkedHashMap<>();
        for (PointScoreRow row : teachingRepository.findPointScoreRows(
                null, classId, null, null, null)) {
            if (row == null || blank(row.pointId())) {
                continue;
            }
            bestByStudent.computeIfAbsent(row.pointId(), key -> new LinkedHashMap<>())
                    .merge(row.studentId(), row.score(), Math::max);
            latestByStudent.computeIfAbsent(row.pointId(), key -> new LinkedHashMap<>())
                    .put(row.studentId(), row.score());
        }
        Map<String, Double> bestByPoint = new LinkedHashMap<>();
        for (String pointId : pointIds) {
            Map<String, Double> students = bestByStudent.get(pointId);
            if (students == null || students.isEmpty()) {
                // 兼容旧仓储/历史数据没有逐题明细时，仍按班级统计读取。
                LearningStat legacy = teachingRepository.findLearningStat(
                        null, classId, pointId, null, null, null);
                if (legacy == null || legacy.practiceCount() <= 0) {
                    continue;
                }
                attempted.add(pointId);
                practiceCounts.add(legacy.practiceCount());
                bestScores.add(legacy.bestScore());
                recentScores.add(legacy.latestScore());
                bestByPoint.put(pointId, legacy.bestScore());
                continue;
            }
            double averageBest = students.values().stream()
                    .mapToDouble(Double::doubleValue).average().orElse(0);
            double averageLatest = latestByStudent.getOrDefault(pointId, Map.of())
                    .values().stream().mapToDouble(Double::doubleValue).average().orElse(averageBest);
            attempted.add(pointId);
            practiceCounts.add(students.size());
            bestScores.add(averageBest);
            recentScores.add(averageLatest);
            bestByPoint.put(pointId, averageBest);
        }
        if (attempted.isEmpty()) {
            return Map.of();
        }
        List<String> weak = teachingRule.weakPoints(new TeachingRule.KnowledgeStat(attempted, practiceCounts,
                bestScores, recentScores), threshold);
        Map<String, Double> result = new LinkedHashMap<>();
        for (String pointId : weak) {
            result.put(pointId, bestByPoint.get(pointId));
        }
        return result;
    }

    @Transactional
    public AppResult<Void> feedback(String credential, FeedbackCommand command) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        AnswerRecord answer = teachingRepository.findAnswer(command.answerId()).orElse(null);
        if (answer == null) {
            return AppResult.fail("作答记录不存在");
        }
        Exercise exercise = teachingRepository.findExercise(answer.exerciseId()).orElse(null);
        if (exercise == null) {
            return AppResult.fail("练习任务不存在，无法确认班级归属");
        }
        if (blank(exercise.classId())) {
            return AppResult.fail("练习任务缺少班级归属，无法操作");
        }
        if (!ownsClass(auth.accountId(), exercise.classId())) {
            return AppResult.fail("只能评价自己班级的作答");
        }
        if (command.score() == null && (command.scores() == null || command.scores().isEmpty())
                && answer.score() <= 0) {
            return AppResult.fail("请先录入得分");
        }
        if (command.score() != null && (command.score() < 0 || command.score() > 100)) {
            return AppResult.fail("得分应在0-100之间");
        }
        if (blank(command.feedback())) {
            return AppResult.fail("请填写反馈内容");
        }
        List<AnswerItem> answerItems = teachingRepository.findAnswerItems(command.answerId());
        Set<String> itemQuestions = answerItems.stream()
                .map(AnswerItem::questionId)
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());
        List<ScoreItem> itemScores = command.scores() == null ? List.of() : command.scores().stream()
                .filter(item -> item != null && !blank(item.questionId()) && item.score() != null)
                .toList();
        if (!itemScores.isEmpty() && itemScores.size() != itemQuestions.size()) {
            return AppResult.fail("请为每道题录入得分");
        }
        for (ScoreItem item : itemScores) {
            if (!itemQuestions.contains(item.questionId())) {
                return AppResult.fail("题目不属于本次作答：" + item.questionId());
            }
            if (item.score() < 0 || item.score() > 100) {
                return AppResult.fail("题目得分应在0-100之间");
            }
        }
        Double aggregate = command.score();
        if (!itemScores.isEmpty()) {
            // 教师逐题评分时，整卷分一律由逐题分重算，保证总分与逐题分同源。
            aggregate = TeachingStatus.round1(teachingRule.average(
                    itemScores.stream().map(ScoreItem::score).toList()));
        }
        if (aggregate == null) {
            aggregate = answer.score();
        }
        String content = command.feedback().trim();
        double effectiveScore = aggregate;
        // 重复提交同样的反馈（内容与得分都未变化）时保持幂等：
        // 不重复更新状态，也不重复发送 TEACHER_FEEDBACK 通知。
        TeacherFeedback previous = teachingRepository.findTeacherFeedback(command.answerId()).orElse(null);
        if (previous != null && content.equals(previous.content())
                && Double.compare(effectiveScore, answer.score()) == 0) {
            return AppResult.ok(null);
        }
        for (ScoreItem item : itemScores) {
            teachingRepository.updateAnswerItemScore(command.answerId(), item.questionId(),
                    Math.max(0.0, Math.min(100.0, item.score())));
        }
        teachingRepository.updateAnswerScore(command.answerId(), effectiveScore);
        LocalDateTime now = LocalDateTime.now();
        teachingRepository.updateAnswerStatus(command.answerId(), TeachingStatus.ANSWER_GRADED,
                content, auth.accountId(), now);
        teachingRepository.saveTeacherFeedback(command.answerId(), auth.accountId(), content, now);
        String scoreText = effectiveScore == Math.rint(effectiveScore)
                ? String.valueOf((int) effectiveScore)
                : String.valueOf(effectiveScore);
        String notice = scoreText == null
                ? "教师反馈：" + content
                : "教师反馈：" + content
                        + (content.matches(".*[。！？!?；;]$") ? " 得分：" : "，得分：")
                        + scoreText;
        notificationService.sendInApp(answer.studentId(), notice, "TEACHER_FEEDBACK");
        return AppResult.ok(null);
    }

    @Transactional
    public AppResult<Void> score(String credential, ScoreCommand command) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (command == null || blank(command.answerId())) {
            return AppResult.fail("作答记录不能为空");
        }
        AnswerRecord answer = teachingRepository.findAnswer(command.answerId()).orElse(null);
        if (answer == null) {
            return AppResult.fail("作答记录不存在");
        }
        Exercise exercise = teachingRepository.findExercise(answer.exerciseId()).orElse(null);
        if (exercise == null) {
            return AppResult.fail("练习任务不存在，无法确认班级归属");
        }
        if (blank(exercise.classId())) {
            return AppResult.fail("练习任务缺少班级归属，无法操作");
        }
        if (!ownsClass(auth.accountId(), exercise.classId())) {
            return AppResult.fail("只能批改自己班级的作答");
        }
        Double aggregate = aggregateScore(command);
        if (aggregate == null) {
            return AppResult.fail("请录入题目得分");
        }
        teachingRepository.updateAnswerScore(command.answerId(), aggregate);
        if (command.scores() != null) {
            for (ScoreItem item : command.scores()) {
                if (item == null || blank(item.questionId()) || item.score() == null) {
                    continue;
                }
                teachingRepository.updateAnswerItemScore(command.answerId(), item.questionId(),
                        Math.max(0.0, Math.min(100.0, item.score())));
            }
        }
        return AppResult.ok(null);
    }

    @Transactional(readOnly = true)
    public AppResult<AnswerDetailView> answerDetail(String credential, String answerId) {
        Auth auth = authenticate(credential, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        AnswerRecord answer = teachingRepository.findAnswer(answerId).orElse(null);
        if (answer == null) {
            return AppResult.fail("作答记录不存在");
        }
        Exercise exercise = teachingRepository.findExercise(answer.exerciseId()).orElse(null);
        if (exercise == null) {
            return AppResult.fail("练习任务不存在，无法确认班级归属");
        }
        if (blank(exercise.classId())) {
            return AppResult.fail("练习任务缺少班级归属，无法操作");
        }
        if (!ownsClass(auth.accountId(), exercise.classId())) {
            return AppResult.fail("只能查看自己班级的作答");
        }
        List<Question> questions = exercise == null ? List.of()
                : teachingRepository.findExerciseQuestions(exercise.exerciseId());
        Map<String, Question> byId = new HashMap<>();
        for (Question question : questions) {
            byId.put(question.questionId(), question);
        }
        List<AnswerItem> records = teachingRepository.findAnswerItems(answerId);
        TeachingStatus.Status status = TeachingStatus.answer(answer.status());
        boolean scored = TeachingStatus.ANSWER_GRADED.equals(status.code())
                || TeachingStatus.ANSWER_SUBMITTED.equals(status.code());
        List<AnswerItemView> items = new ArrayList<>();
        for (AnswerItem item : records) {
            Question question = byId.get(item.questionId());
            String standard = item.questionVersion() > 0
                    ? versionedStandard(item.questionId(), item.questionVersion()) : null;
            if (standard == null && question != null) {
                standard = question.answer() == null || question.answer().isBlank()
                        ? question.standardJson() : question.answer();
            }
            items.add(new AnswerItemView(
                    item.questionId(),
                    question == null ? null : question.type(),
                    question == null ? null : question.stem(),
                    item.answer(),
                    scored ? item.score() : null,
                    toDifferenceViews(item.differences()),
                    standard,
                    item.questionVersion(),
                    question == null ? null : question.documentId(),
                    null,
                    null,
                    null));
        }
        TeacherFeedback feedback = teachingRepository.findTeacherFeedback(answerId).orElse(null);
        List<DifferenceItem> differences = teachingRepository.findDifferences(answerId, null);
        if (differences == null) {
            differences = List.of();
        }
        AnswerTiming timing = teachingRepository.findAnswerTiming(answerId).orElse(null);
        return AppResult.ok(new AnswerDetailView(
                answer,
                status.code(),
                status.label(),
                List.copyOf(items),
                toDifferenceViews(differences),
                // 系统反馈只由自动比对结果生成，教师反馈通过 teacherFeedback 单独返回。
                systemFeedback(status, differences),
                feedback,
                timing,
                timing == null ? 0L : Math.max(0, timing.durationSeconds())));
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

    /** 系统反馈只描述自动比对结果；教师反馈不要复用该字段。 */
    private String systemFeedback(TeachingStatus.Status status, List<DifferenceItem> differences) {
        if (TeachingStatus.ANSWER_PENDING_REVIEW.equals(status.code())) {
            return "自动比对失败，待教师批改";
        }
        if (differences == null || differences.isEmpty()) {
            return "自动比对未发现差异";
        }
        return "自动比对发现 " + differences.size() + " 项差异";
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<TeacherAnswerItem>> answers(
            String credential, String classId, String exerciseId, String studentId,
            Integer page, Integer size) {
        return answers(credential, classId, exerciseId, studentId, null, page, size);
    }

    public AppResult<PageResult<TeacherAnswerItem>> answers(
            String credential, String classId, String exerciseId, String studentId, String status,
            Integer page, Integer size) {
        Auth auth = authenticate(credential, classId);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        List<String> classIds;
        if (blank(classId)) {
            classIds = teacherClassIds(auth.accountId());
        } else {
            String ownershipError = classOwnershipError(auth.accountId(), classId, "只能查看自己班级的作答");
            if (ownershipError != null) {
                return AppResult.fail(ownershipError);
            }
            classIds = List.of(classId);
        }
        List<TeacherAnswerItem> all = new ArrayList<>();
        for (String currentClassId : classIds) {
            String className = teachingAdminRepository.findClass(currentClassId)
                    .map(TeachingClass::name).orElse(currentClassId);
            List<Exercise> exercises = teachingRepository.findExercises(
                    currentClassId, null, 1, MAX_SIZE).records();
            List<ClassMember> members = teachingAdminRepository.findClassMembers(currentClassId);
            for (Exercise exercise : exercises) {
                if (!blank(exerciseId) && !exerciseId.equals(exercise.exerciseId())) {
                    continue;
                }
                for (ClassMember member : members) {
                    if (!blank(studentId) && !studentId.equals(member.studentId())) {
                        continue;
                    }
                    for (AnswerRecord answer : teachingRepository.findAnswers(
                            member.studentId(), exercise.exerciseId())) {
                        String studentName = accountRepository.findById(answer.studentId())
                                .map(Account::name).orElse(answer.studentId());
                        TeachingStatus.Status answerStatus = TeachingStatus.answer(answer.status());
                        if (!blank(status) && !status.equalsIgnoreCase(answerStatus.code())) {
                            continue;
                        }
                        long duration = teachingRepository.findAnswerTiming(answer.answerId())
                                .map(AnswerTiming::durationSeconds).orElse(0L);
                        all.add(new TeacherAnswerItem(
                                answer.answerId(),
                                answer.answerId(),
                                answer.studentId(),
                                studentName,
                                exercise.exerciseId(),
                                exercise.name(),
                                exercise.name(),
                                answer.submittedAt(),
                                TeachingStatus.scoreOrNull(answer.score(), answer.status()),
                                answerStatus.label(),
                                answerStatus.code(),
                                answerStatus.label(),
                                Math.max(0, duration),
                                currentClassId,
                                className));
                    }
                }
            }
        }
        all.sort(Comparator.comparing(
                TeacherAnswerItem::submittedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        int p = normalizePage(page == null ? DEFAULT_PAGE : page);
        int s = normalizeSize(size == null ? DEFAULT_SIZE : size);
        int from = Math.min((p - 1) * s, all.size());
        int to = Math.min(from + s, all.size());
        return AppResult.ok(new PageResult<>(all.subList(from, to), all.size(), p, s));
    }

    private static Double aggregateScore(ScoreCommand command) {
        if (command.scores() != null && !command.scores().isEmpty()) {
            double total = 0.0;
            int count = 0;
            for (ScoreItem item : command.scores()) {
                if (item == null || item.score() == null) {
                    continue;
                }
                double value = Math.max(0.0, Math.min(100.0, item.score()));
                total += value;
                count++;
            }
            if (count > 0) {
                return Math.round(total / count * 10.0) / 10.0;
            }
        }
        if (command.score() != null) {
            return Math.max(0.0, Math.min(100.0, command.score()));
        }
        return null;
    }

    private Auth authenticate(String credential, String classId) {
        LoginUser user = sessionRepository.findByCredential(credential).orElse(null);
        if (user == null) {
            return new Auth(false, "登录已失效，请重新登录", null);
        }
        Account account = accountRepository.findById(user.accountId()).orElse(null);
        if (account == null) {
            return new Auth(false, "账号不存在", null);
        }
        if (!identityRule.isEnabled(account)) {
            return new Auth(false, "账号已停用，请联系管理员", null);
        }
        if (user.identity() != IdentityType.TEACHER || !identityRule.hasRole(account, IdentityType.TEACHER)) {
            return new Auth(false, "只有教师可以访问教学功能", null);
        }
        DataScope scope = identityRule.resolveScope(user, null, classId);
        if (scope != DataScope.OWN_CLASS) {
            return new Auth(false, "当前身份不能访问这个班级", null);
        }
        return new Auth(true, "成功", account.accountId());
    }

    private boolean ownsClass(String teacherId, String classId) {
        return teachingAdminRepository.findClass(classId)
                .map(teachingClass -> teacherId.equals(teachingClass.teacherId()))
                .orElse(false);
    }

    private String classOwnershipError(String teacherId, String classId, String forbiddenMessage) {
        if (blank(classId)) {
            return "请选择班级";
        }
        TeachingClass teachingClass = teachingAdminRepository.findClass(classId).orElse(null);
        if (teachingClass == null) {
            return "班级不存在";
        }
        if (!teacherId.equals(teachingClass.teacherId())) {
            return forbiddenMessage;
        }
        return null;
    }

    private List<String> teacherClassIds(String teacherId) {
        return teachingAdminRepository.findClasses(null, teacherId, 1, MAX_SIZE).records().stream()
                .map(TeachingClass::classId)
                .collect(Collectors.toList());
    }

    private String resolveClassId(String teacherId, String classId) {
        if (!blank(classId)) {
            return classId;
        }
        return teacherClassIds(teacherId).stream().findFirst().orElse(null);
    }

    private <T> PageResult<T> merge(List<PageResult<T>> pages, int page, int size) {
        List<T> all = pages.stream().flatMap(result -> result.records().stream()).collect(Collectors.toList());
        int from = Math.min((page - 1) * size, all.size());
        int to = Math.min(from + size, all.size());
        return new PageResult<>(all.subList(from, to), all.size(), page, size);
    }

    private String serializeStandard(Object standard) {
        if (standard == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(standard);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("标准答案序列化失败");
        }
    }

    private String versionedStandard(String questionId, int questionVersion) {
        if (questionVersion <= 0) {
            return null;
        }
        return teachingRepository.findQuestionVersion(questionId, questionVersion)
                .map(Question::standardJson)
                .filter(answer -> answer != null && !answer.isBlank())
                .orElse(null);
    }

    private static List<String> splitIds(String value) {
        if (blank(value)) {
            return List.of();
        }
        return java.util.Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(item -> !item.isBlank())
                .collect(Collectors.toList());
    }

    private static int normalizePage(int page) {
        return FunctionHelpers.normalizePage(page);
    }

    private static int normalizeSize(int size) {
        return FunctionHelpers.normalizeSize(size);
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static String blankToNull(String value) {
        return blank(value) ? null : value;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean isSubmittedAnswer(AnswerRecord answer) {
        if (answer == null || answer.status() == null) {
            return false;
        }
        String status = answer.status().trim().toUpperCase(java.util.Locale.ROOT);
        return !(status.contains("草稿") || status.contains(DRAFT));
    }

    private static boolean isObjectiveType(String questionType) {
        return isChoiceType(questionType) || "判断".equals(trimType(questionType))
                || "判断题".equals(trimType(questionType))
                || "judgement".equalsIgnoreCase(trimType(questionType))
                || "judgment".equalsIgnoreCase(trimType(questionType))
                || "true_false".equalsIgnoreCase(trimType(questionType))
                || "truefalse".equalsIgnoreCase(trimType(questionType));
    }

    private static boolean isChoiceType(String questionType) {
        String type = trimType(questionType);
        return "单选".equals(type) || "单选题".equals(type)
                || "single".equalsIgnoreCase(type) || "single_choice".equalsIgnoreCase(type)
                || "singlechoice".equalsIgnoreCase(type)
                || "多选".equals(type) || "多选题".equals(type)
                || "multiple".equalsIgnoreCase(type) || "multi".equalsIgnoreCase(type)
                || "multiple_choice".equalsIgnoreCase(type) || "multiplechoice".equalsIgnoreCase(type);
    }

    private static String trimType(String questionType) {
        return questionType == null ? "" : questionType.trim();
    }

    private static final Set<String> SUPPORTED_QUESTION_TYPES = Set.of(
            "切割", "要素标注", "关系标注", "综合标注", "单选", "多选", "判断",
            "cut", "cutting", "segment", "segmentation",
            "element", "elements", "relation", "relations",
            "composite", "single", "single_choice", "singlechoice",
            "multiple", "multi", "multiple_choice", "multiplechoice",
            "judgement", "judgment", "true_false", "truefalse");

    /** 选择题答案必须逐个落在选项集合内；多选题必须给出两个及以上不同选项。 */
    private static boolean validChoiceAnswer(String type, List<String> options, String answer) {
        if (blank(answer)) {
            return false;
        }
        List<String> filled = options == null ? List.of() : options.stream()
                .filter(option -> option != null && !option.isBlank())
                .map(String::trim)
                .toList();
        if (filled.size() < 2) {
            return false;
        }
        List<String> tokens = java.util.Arrays.stream(answer.split("[,，;；/\\s]+"))
                .map(String::trim)
                .filter(token -> !token.isEmpty())
                .toList();
        if (tokens.isEmpty()) {
            return false;
        }
        String normalized = trimType(type).toLowerCase(java.util.Locale.ROOT);
        boolean multiple = normalized.equals("多选")
                || normalized.equals("multiple") || normalized.equals("multi")
                || normalized.equals("multiple_choice") || normalized.equals("multiplechoice");
        if (!multiple && tokens.size() != 1) {
            return false;
        }
        Set<String> seen = new java.util.HashSet<>();
        for (String token : tokens) {
            String key = token.toUpperCase(java.util.Locale.ROOT);
            if (!seen.add(key) || !matchesOption(token, filled)) {
                return false;
            }
        }
        return true;
    }

    private static boolean validJudgementAnswer(String answer) {
        if (blank(answer)) {
            return false;
        }
        String value = answer.trim().toLowerCase(java.util.Locale.ROOT);
        return value.equals("正确") || value.equals("错误")
                || value.equals("对") || value.equals("错")
                || value.equals("true") || value.equals("false")
                || value.equals("1") || value.equals("0");
    }

    private static boolean matchesOption(String token, List<String> options) {        String value = token.trim();
        if (value.matches("(?i)^[A-Z]$")) {
            int index = Character.toUpperCase(value.charAt(0)) - 'A';
            return index >= 0 && index < options.size();
        }
        if (value.matches("(?i)^选项\\s*[A-Z]$")) {
            int index = Character.toUpperCase(value.charAt(value.length() - 1)) - 'A';
            return index >= 0 && index < options.size();
        }
        return options.stream().anyMatch(option -> option.equalsIgnoreCase(value));
    }

    private record Auth(boolean ok, String message, String accountId) {
    }
}
