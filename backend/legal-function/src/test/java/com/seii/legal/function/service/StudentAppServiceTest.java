package com.seii.legal.function.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountChangeLog;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.AnswerItem;
import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.AnswerTiming;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.DifferenceItem;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Exercise;
import com.seii.legal.data.entity.ImportRecord;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.LearningRecord;
import com.seii.legal.data.entity.LearningStat;
import com.seii.legal.data.entity.PointScoreRow;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.entity.QuestionVersion;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.StudentAccountResult;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskProgress;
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
import com.seii.legal.function.dto.student.AnswerSubmitCommand;
import com.seii.legal.function.dto.student.DifferenceItemView;
import com.seii.legal.function.dto.student.LearningView;
import com.seii.legal.function.dto.student.MaterialView;
import com.seii.legal.function.dto.student.StudentAnswerItem;
import com.seii.legal.function.dto.student.StudentAnswersView;
import com.seii.legal.function.dto.student.StudentExerciseDetailView;
import com.seii.legal.function.dto.student.StudentExercisesView;
import com.seii.legal.function.dto.student.StudentMaterialsView;
import com.seii.legal.function.dto.student.StudentQuestionView;
import com.seii.legal.function.dto.student.SubmitAnswerResult;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.notification.NotificationService;
import com.seii.legal.rule.task.TaskRule;
import com.seii.legal.rule.teaching.TeachingRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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

class StudentAppServiceTest {

    private final LocalDateTime now = LocalDateTime.now();
    private final FakeSessionRepository sessions = new FakeSessionRepository();
    private final FakeAccountRepository accounts = new FakeAccountRepository(
            new Account("u1", "student1", "pw", "张同学", "法学2501", AccountStatus.ENABLED,
                    List.of(new Role("STUDENT", "学生", SystemType.TEACHING))));
    private final FakeTeachingAdminRepository teachingAdmin = new FakeTeachingAdminRepository(
            new TeachingClass("c1", "C1", "法学2501", "t1", "2026", now));
    private final FakeTeachingRepository teaching = new FakeTeachingRepository();
    private final FakeDocumentRepository documents = new FakeDocumentRepository();
    private final FakeFileRepository files = new FakeFileRepository();
    private final FakeIdentityRule identity = new FakeIdentityRule(Set.of(IdentityType.STUDENT), DataScope.OWN_CLASS);
    private final FakeTeachingRule teachingRule = new FakeTeachingRule();
    private final FakeTaskRule taskRule = new FakeTaskRule();
    private final StudentAppService service = new StudentAppService(
            sessions, accounts, teachingAdmin, teaching, documents, files, identity, teachingRule, taskRule,
            new ObjectMapper(), new FakeNotificationService());

    @BeforeEach
    void setUp() {
        sessions.saved.put("cred", new LoginUser("u1", SystemType.TEACHING, IdentityType.STUDENT,
                "cred", now.plusHours(1)));
    }

    @Test
    void materialsListPublishedClassMaterialsWithLearningProgress() {
        teaching.pointPool = List.of(new KnowledgePoint("kp1", "命题要素", "说明", null,
                "命题要素", "t1", now.minusDays(2), "中"));
        teaching.materials = List.of(material("m1", "c1"), material("m2", "c1"));
        teaching.learningRecords.put("m1", new LearningRecord("u1", "m1", now.minusHours(1), 120));

        AppResult<StudentMaterialsView> result = service.materials("cred");

        assertTrue(result.success());
        assertEquals(2, result.data().materials().size());
        assertEquals("c1", teaching.lastMaterialClassId);
        assertEquals("已发布", teaching.lastMaterialStatus);
        MaterialView first = result.data().materials().get(0);
        assertEquals("m1", first.id());
        assertEquals("讲义", first.type());
        assertEquals("v1.2", first.guideVersion());
        assertEquals(List.of("kp1"), first.points());
        assertEquals(List.of("命题要素"), first.pointNames());
        assertEquals(now.minusHours(2), first.publishedAt());
        assertTrue(first.studied());
        assertEquals(120L, first.materialDurationSeconds());
        assertEquals("已学习", first.completionStatus());
        assertFalse(result.data().materials().get(1).studied());
    }

    @Test
    void materialsRequireStudentRole() {
        identity.roles = Set.of(IdentityType.TEACHER);

        AppResult<StudentMaterialsView> result = service.materials("cred");

        assertFalse(result.success());
        assertEquals("只有学生可以访问", result.message());
    }

    @Test
    void exercisesShowCompletionAndRemainingTime() {
        teaching.exercises = List.of(exercise("e1", "c1", now.plusDays(1), "已发布"));
        teaching.answersByStudent.put("e1", List.of(answer("a1", "e1", "u1", 80, "已提交", now)));
        teachingRule.completionResult = "已提交";

        AppResult<StudentExercisesView> result = service.exercises("cred");

        assertTrue(result.success());
        assertEquals(1, result.data().exercises().size());
        var view = result.data().exercises().get(0);
        assertEquals("e1", view.id());
        assertEquals("已提交", view.completionStatus());
        assertTrue(view.remainingSeconds() > 0);
        assertFalse(view.overdue());
        assertTrue(view.allowRedo());
    }

    @Test
    void exerciseDetailRejectsExerciseFromAnotherClass() {
        teaching.exercise = exercise("e1", "c2", now.plusDays(1), "已发布");

        AppResult<StudentExerciseDetailView> result = service.exerciseDetail("cred", "e1");

        assertFalse(result.success());
        assertEquals("练习任务不存在", result.message());
    }

    @Test
    void exerciseDetailReturnsQuestionsInExerciseOrder() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布");
        teaching.questionPool = List.of(question("q2"), question("q1"));

        AppResult<StudentExerciseDetailView> result = service.exerciseDetail("cred", "e1");

        assertTrue(result.success());
        assertEquals(List.of("q1", "q2"),
                result.data().questions().stream().map(StudentQuestionView::questionId).toList());
    }

    @Test
    void exerciseDetailHidesStandardAnswerBeforeDeadline() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布");
        teaching.questionPool = List.of(question("q1"), question("q2"));

        AppResult<StudentExerciseDetailView> result = service.exerciseDetail("cred", "e1");

        assertTrue(result.success());
        assertNull(result.data().questions().get(0).standardAnswer());
    }

    @Test
    void exerciseDetailShowsStandardAnswerAfterDeadline() {
        teaching.exercise = exercise("e1", "c1", now.minusDays(1), "已发布");
        teaching.questionPool = List.of(question("q1"), question("q2"));

        AppResult<StudentExerciseDetailView> result = service.exerciseDetail("cred", "e1");

        assertTrue(result.success());
        assertEquals("A", result.data().questions().get(0).standardAnswer());
    }

    @Test
    void saveDraftStoresAggregateAnswers() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布");

        AppResult<AnswerDraftResult> result = service.saveDraft("cred",
                new AnswerDraftCommand("e1", List.of(new AnswerDraftItem("q1", "甲"))));

        assertTrue(result.success());
        assertNotNull(result.data().savedAt());
        assertEquals("u1", teaching.savedDraft.studentId());
        assertEquals("e1", teaching.savedDraft.exerciseId());
        assertEquals("DRAFT", teaching.savedDraft.status());
        assertTrue(teaching.savedDraft.answer().contains("q1"));
        assertTrue(teaching.savedDraft.answer().contains("甲"));
    }

    @Test
    void submitScoresEachQuestionAveragesAndSavesDifferences() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布", false);
        teaching.questionPool = List.of(question("q1"), question("q2"));
        teachingRule.scores.put("80", new TeachingRule.Score(80,
                List.of(new DifferenceItem("标签选择", "P1", "SF", "GF", "注意"))));
        teachingRule.scores.put("60", new TeachingRule.Score(60,
                List.of(new DifferenceItem("关系方向", "R1", "S", "A", "方向"))));
        teachingRule.averageResult = 70.0;
        teaching.saveAnswerId = "a1";

        AppResult<SubmitAnswerResult> result = service.submit("cred",
                new AnswerSubmitCommand("e1",
                        List.of(new AnswerDraftItem("q1", "80"), new AnswerDraftItem("q2", "60")),
                        "req-1"));

        assertTrue(result.success(), result.message());
        assertEquals("a1", result.data().answerId());
        assertEquals(70.0, result.data().score());
        assertEquals("SUBMITTED", result.data().statusCode());
        assertEquals("已提交", result.data().statusLabel());
        // FR-ANS-09：答案未发布时标准值和差异明细不返回给学生，但服务端仍保存供教师批改。
        assertEquals(0, result.data().differences().size());
        assertTrue(result.data().systemFeedback().contains("发布后"));
        assertEquals(2, result.data().items().size());
        assertEquals("q1", result.data().items().get(0).questionId());
        assertEquals("req-1", teaching.lastRequestId);
        assertEquals(70.0, teaching.updatedScore);
        assertEquals(2, teaching.savedDifferences.size());
        assertEquals(List.of(80.0, 60.0), teachingRule.lastScores);
        assertEquals(2, teaching.savedAnswerItems.size());
        assertEquals("q1", teaching.savedAnswerItems.get(0).questionId());
        assertNotNull(teaching.savedTiming);
        assertEquals("a1", teaching.savedTiming.answerId());
    }

    @Test
    void submitRejectsExpiredExercise() {
        teaching.exercise = exercise("e1", "c1", now.minusMinutes(1), "已发布");
        taskRule.canSubmitResult = false;

        AppResult<SubmitAnswerResult> result = service.submit("cred",
                new AnswerSubmitCommand("e1", List.of(), "req-1"));

        assertFalse(result.success());
        assertEquals("练习任务已截止", result.message());
        assertNull(teaching.savedAnswer);
    }

    @Test
    void submitRejectsSecondSubmissionWhenRedoDisallowed() {
        teaching.exercise = new Exercise("e1", "c1", "t1", "练习e1", List.of("q1", "q2"),
                now.plusDays(1), "已发布", now.minusDays(1), "练习说明", false, "v1.2", now.minusDays(1));
        teaching.answersByStudent.put("e1",
                List.of(answer("a1", "e1", "u1", 80, "已提交", now.minusDays(1))));

        AppResult<SubmitAnswerResult> result = service.submit("cred",
                new AnswerSubmitCommand("e1", List.of(), "req-2"));

        assertFalse(result.success());
        assertEquals("该练习不允许重做", result.message());
        assertNull(teaching.savedAnswer);
    }

    @Test
    void submitReplaysExistingRequestWithoutOverwritingGradedAnswer() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布");
        teaching.questionPool = List.of(question("q1"), question("q2"));
        teaching.answerByRequest = Optional.of(
                answer("a1", "e1", "u1", 77.5, "已批改", now.minusHours(1)));
        teachingRule.scores.put("10", new TeachingRule.Score(10, List.of()));

        AppResult<SubmitAnswerResult> result = service.submit("cred",
                new AnswerSubmitCommand("e1",
                        List.of(new AnswerDraftItem("q1", "10")), "req-1"));

        assertTrue(result.success(), result.message());
        assertEquals("a1", result.data().answerId());
        assertEquals(77.5, result.data().score());
        assertNull(teaching.savedAnswer);
        assertEquals(0.0, teaching.updatedScore);
        assertEquals(List.of(), teaching.savedAnswerItems);
    }

    @Test
    void submitIgnoresDraftWhenRedoDisallowed() {
        teaching.exercise = new Exercise("e1", "c1", "t1", "练习e1", List.of("q1", "q2"),
                now.plusDays(1), "已发布", now.minusDays(1), "练习说明", false, "v1.2", now.minusDays(1));
        teaching.questionPool = List.of(question("q1"), question("q2"));
        teaching.answersByStudent.put("e1",
                List.of(answer("d1", "e1", "u1", 0, "DRAFT", now.minusHours(1))));

        AppResult<SubmitAnswerResult> result = service.submit("cred",
                new AnswerSubmitCommand("e1", List.of(), "req-3"));

        assertTrue(result.success());
        assertNotNull(teaching.savedAnswer);
    }

    @Test
    void submitRequiresRequestId() {
        AppResult<SubmitAnswerResult> result = service.submit("cred",
                new AnswerSubmitCommand("e1", List.of(), " "));

        assertFalse(result.success());
        assertEquals("请求标识不能为空", result.message());
    }

    @Test
    void answersAreListedNewestFirstForCurrentStudent() {
        identity.scope = DataScope.OWN_ANSWERS;
        AnswerRecord older = answer("a1", "e1", "u1", 70, "已提交", now.minusDays(1));
        AnswerRecord newer = answer("a2", "e1", "u1", 90, "已提交", now);
        teaching.answersByStudent.put("e1", List.of(older, newer));

        AppResult<StudentAnswersView> result = service.answers("cred", "e1");

        assertTrue(result.success());
        assertEquals(List.of("a2", "a1"),
                result.data().answers().stream().map(StudentAnswerItem::answerId).toList());
        assertEquals("u1", teaching.lastAnswersStudentId);
    }

    @Test
    void answerDetailRejectsAnotherStudentsAnswer() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.answers.put("a2", answer("a2", "e1", "u2", 80, "已提交", now));

        AppResult<AnswerDetailView> result = service.answerDetail("cred", "a2");

        assertFalse(result.success());
        assertEquals("无权查看该作答记录", result.message());
    }

    @Test
    void answerDetailReturnsDifferencesAndTeacherFeedback() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布", true);
        teaching.answers.put("a1", answer("a1", "e1", "u1", 80, "已提交", now));
        teaching.differences.put("a1", List.of(new DifferenceItem("标签选择", "P1", "SF", "GF", "注意")));
        teaching.teacherFeedback.put("a1", new TeacherFeedback("a1", "t1", "继续努力", now));

        AppResult<AnswerDetailView> result = service.answerDetail("cred", "a1");

        assertTrue(result.success());
        assertEquals(1, result.data().differences().size());
        assertNotNull(result.data().teacherFeedback());
        assertEquals("继续努力", result.data().teacherFeedback().content());
        assertTrue(result.data().systemFeedback().contains("差异"));
    }

    @Test
    void answerDetailHidesDifferencesUntilAnswersPublished() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布");
        teaching.answers.put("a1", answer("a1", "e1", "u1", 80, "已提交", now));
        teaching.questionPool = List.of(question("q1"));
        teaching.differences.put("a1", List.of(new DifferenceItem("标签选择", "P1", "SF", "GF", "注意")));
        teaching.answerItems.put("a1", List.of(new AnswerItem("i1", "a1", "q1", "B",
                0.0, List.of(new DifferenceItem("标签选择", "P1", "SF", "GF", "注意")))));

        AppResult<AnswerDetailView> result = service.answerDetail("cred", "a1");

        assertTrue(result.success());
        assertTrue(result.data().differences().isEmpty());
        assertEquals("标准答案发布后可查看差异", result.data().systemFeedback());
        assertTrue(result.data().items().get(0).differences().isEmpty());
        assertNull(result.data().items().get(0).standardAnswer());
    }

    @Test
    void answerDetailReportsTeacherFeedbackMissing() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.answers.put("a1", answer("a1", "e1", "u1", 80, "已提交", now));
        teaching.differences.put("a1", List.of(new DifferenceItem("标签选择", "P1", "SF", "GF", "注意")));

        AppResult<AnswerDetailView> result = service.answerDetail("cred", "a1");

        assertTrue(result.success());
        assertEquals("教师还没有填写反馈", result.message());
        assertNull(result.data().teacherFeedback());
    }

    @Test
    void answerDetailReturnsZeroScoreWithoutDifferences() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.answers.put("a1", answer("a1", "e1", "u1", 0, "已提交", now));

        AppResult<AnswerDetailView> result = service.answerDetail("cred", "a1");

        assertTrue(result.success());
        assertTrue(result.data().differences().isEmpty());
    }

    @Test
    void learningReturnsMaterialsAnswersAndStats() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.materials = List.of(material("m1", "c1"));
        teaching.learningRecords.put("m1", new LearningRecord("u1", "m1", now.minusHours(1), 60));
        teaching.answersByStudent.put("e1", List.of(answer("a1", "e1", "u1", 88, "已提交", now)));
        teaching.exercises = List.of(exercise("e1", "c1", now.plusDays(1), "已发布"));
        teaching.questionPool = List.of(question("q1"));
        teaching.learningStat = new LearningStat(1, 88, 88, "已提交");
        teaching.pointPool = List.of(new KnowledgePoint("kp1", "支持关系", "说明", null,
                "关系", "t1", now, "中"));
        teaching.pointScoreRows = List.of(new PointScoreRow("kp1", "u1", 88, "已提交", now));

        AppResult<LearningView> result = service.learning("cred", "kp1", "e1", null, null);

        assertTrue(result.success());
        assertEquals(1, result.data().materials().size());
        assertEquals(1, result.data().answers().size());
        assertEquals(1, result.data().stats().size());
        assertEquals(1, result.data().points().size());
        assertEquals("支持关系", result.data().points().get(0).pointName());
        assertEquals(88.0, result.data().points().get(0).bestScore());
        assertEquals("c1", teaching.lastStatClassId);
        assertEquals("kp1", teaching.lastStatPointId);
        assertEquals("e1", teaching.lastStatExerciseId);
    }

    @Test
    void learningFiltersMaterialsByReadWindow() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.materials = List.of(material("m1", "c1"), material("m2", "c1"));
        teaching.learningRecords.put("m1", new LearningRecord("u1", "m1", now.minusDays(5), 60));
        teaching.learningRecords.put("m2", new LearningRecord("u1", "m2", now.minusHours(1), 30));

        AppResult<LearningView> result = service.learning("cred", null, null, now.minusDays(1), now);

        assertTrue(result.success());
        assertEquals(List.of("m2"),
                result.data().materials().stream().map(MaterialView::id).toList());
    }

    @Test
    void learningRequiresOwnAnswersScope() {
        identity.scope = DataScope.OWN_CLASS;

        AppResult<LearningView> result = service.learning("cred", null, null, null, null);

        assertFalse(result.success());
        assertEquals("当前身份不能查看该数据", result.message());
    }

    @Test
    void exercisesMarkLearningWhenDraftExists() {
        teaching.exercises = List.of(exercise("e1", "c1", now.plusDays(1), "已发布"));
        teaching.savedDraft = new AnswerRecord("d1", "e1", "u1", null, "[]", now, 0, "DRAFT",
                null, null);
        teachingRule.completionResult = "未开始";

        AppResult<StudentExercisesView> result = service.exercises("cred");

        assertTrue(result.success());
        assertEquals("学习中", result.data().exercises().get(0).completionStatus());
    }

    @Test
    void exercisesKeepOverdueWhenDraftExists() {
        teaching.exercises = List.of(exercise("e1", "c1", now.minusDays(1), "已发布"));
        teaching.savedDraft = new AnswerRecord("d1", "e1", "u1", null, "[]", now, 0, "DRAFT",
                null, null);
        teachingRule.completionResult = "未开始";

        AppResult<StudentExercisesView> result = service.exercises("cred");

        assertTrue(result.success());
        assertEquals("已截止未提交", result.data().exercises().get(0).completionStatus());
    }

    @Test
    void exerciseDetailRejectsUnpublishedExercise() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "草稿");

        AppResult<StudentExerciseDetailView> result = service.exerciseDetail("cred", "e1");

        assertFalse(result.success());
        assertEquals("练习任务尚未发布", result.message());
    }

    @Test
    void submitRejectsUnpublishedExercise() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已撤回");

        AppResult<SubmitAnswerResult> result = service.submit("cred",
                new AnswerSubmitCommand("e1", List.of(), "req-x"));

        assertFalse(result.success());
        assertEquals("练习任务尚未发布", result.message());
        assertNull(teaching.savedAnswer);
    }

    @Test
    void submitRejectsAfterAnswersPublished() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布", true);

        AppResult<SubmitAnswerResult> result = service.submit("cred",
                new AnswerSubmitCommand("e1", List.of(), "req-published"));

        assertFalse(result.success());
        assertEquals("答案已发布，不能继续提交", result.message());
        assertNull(teaching.savedAnswer);
    }

    @Test
    void learningFiltersAnswersByPoint() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.exercises = List.of(
                exercise("e1", "c1", now.plusDays(1), "已发布"),
                new Exercise("e2", "c1", "t1", "练习e2", List.of("q2"), now.plusDays(1),
                        "已发布", now.minusDays(1), "练习说明", true, "v1.2", now.minusDays(1)));
        teaching.questionPool = List.of(question("q1", "kp1"), question("q2", "kp2"));
        teaching.answersByStudent.put("e1", List.of(answer("a1", "e1", "u1", 88, "已提交", now)));
        teaching.answersByStudent.put("e2", List.of(answer("a2", "e2", "u1", 60, "已提交", now)));

        AppResult<LearningView> result = service.learning("cred", "kp1", null, null, null);

        assertTrue(result.success());
        assertEquals(List.of("a1"),
                result.data().answers().stream().map(StudentAnswerItem::answerId).toList());
    }

    @Test
    void materialViewReturnsAttachmentFileNameAndFormat() {
        teaching.materials = List.of(new LearningMaterial("m1", "材料m1", "内容", List.of("kp1"),
                "f1", "c1", "已发布", "t1", now.minusDays(1), "讲义", "v1.2", now.minusHours(2)));
        files.stored.put("f1", new StoredFile("f1", "讲义.pdf", "pdf", new byte[]{1},
                "t1", now, "MATERIAL", null));

        AppResult<StudentMaterialsView> result = service.materials("cred");

        assertTrue(result.success());
        MaterialView view = result.data().materials().get(0);
        assertEquals("f1", view.fileId());
        assertEquals("讲义.pdf", view.fileName());
        assertEquals("pdf", view.fileFormat());
    }

    @Test
    void exerciseListShowsClosedStatusAfterDeadline() {
        teaching.exercises = List.of(exercise("e1", "c1", now.minusMinutes(1), "已发布"));

        AppResult<StudentExercisesView> result = service.exercises("cred");

        assertTrue(result.success());
        var view = result.data().exercises().get(0);
        assertEquals("CLOSED", view.statusCode());
        assertEquals("已截止", view.statusLabel());
        assertEquals("已截止未提交", view.completionLabel());
        assertTrue(view.overdue());
    }

    @Test
    void exerciseDetailReturnsDocumentTitleAndContent() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布");
        teaching.questionPool = List.of(questionWithDocument("q1", "d1"), question("q2"));
        documents.stored.put("d1", new Document("d1", "张某诉李某案", "（2026）民初1号",
                "judgement", "判决书原文内容", null, "t1", now, "TASK",
                com.seii.legal.common.enums.SystemType.TEACHING, "裁判理由：支持关系成立", null));

        AppResult<StudentExerciseDetailView> result = service.exerciseDetail("cred", "e1");

        assertTrue(result.success());
        StudentQuestionView view = result.data().questions().get(0);
        assertEquals("d1", view.documentId());
        assertEquals("张某诉李某案", view.documentTitle());
        assertEquals("判决书原文内容", view.documentText());
        assertEquals("裁判理由：支持关系成立", view.documentReasonText());
        assertEquals("PUBLISHED", result.data().statusCode());
    }

    @Test
    void submitAutoCompareFailureMarksPendingReviewWithoutScore() {
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布");
        teaching.questionPool = List.of(question("q1"), question("q2"));
        teachingRule.scoreThrows = true;

        AppResult<SubmitAnswerResult> result = service.submit("cred",
                new AnswerSubmitCommand("e1",
                        List.of(new AnswerDraftItem("q1", "80"), new AnswerDraftItem("q2", "60")),
                        "req-fail"));

        assertTrue(result.success());
        assertEquals("PENDING_REVIEW", result.data().statusCode());
        assertEquals("待教师批改", result.data().statusLabel());
        assertNull(result.data().score());
        assertEquals(2, result.data().items().size());
        assertNull(result.data().items().get(0).score());
        assertTrue(result.data().systemFeedback().contains("待教师批改"));
        assertEquals("PENDING_REVIEW", teaching.savedAnswer.status());
    }

    @Test
    void answersReturnNullScoreWhilePendingReviewButKeepRealZero() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.answersByStudent.put("e1", List.of(
                answer("a1", "e1", "u1", 0, "待教师批改", now),
                answer("a2", "e1", "u1", 0, "已批改", now.minusMinutes(1))));

        AppResult<StudentAnswersView> result = service.answers("cred", "e1");

        assertTrue(result.success());
        List<StudentAnswerItem> items = result.data().answers();
        assertEquals(2, items.size());
        assertNull(items.get(0).score());
        assertEquals("PENDING_REVIEW", items.get(0).statusCode());
        assertEquals(0.0, items.get(1).score());
        assertEquals("已批改", items.get(1).statusLabel());
    }

    @Test
    void answerDetailSeparatesSystemFeedbackFromTeacherFeedback() {
        identity.scope = DataScope.OWN_ANSWERS;
        AnswerRecord stored = new AnswerRecord("a1", "e1", "u1", null, "[]", now, 88,
                "已批改", "老师写的反馈内容", "t1");
        teaching.answers.put("a1", stored);
        teaching.differences.put("a1", List.of(new DifferenceItem("标签选择", "P1", "SF", "GF", "注意")));
        teaching.teacherFeedback.put("a1", new TeacherFeedback("a1", "t1", "老师写的反馈内容", now));
        teaching.savedTiming = new AnswerTiming("a1", now.minusMinutes(3), now, 180);

        AppResult<AnswerDetailView> result = service.answerDetail("cred", "a1");

        assertTrue(result.success());
        assertTrue(result.data().systemFeedback().contains("差异"));
        assertFalse(result.data().systemFeedback().contains("老师写的反馈内容"));
        assertEquals("老师写的反馈内容", result.data().teacherFeedback().content());
        assertEquals("GRADED", result.data().statusCode());
        assertEquals("已批改", result.data().statusLabel());
        assertEquals(180L, result.data().answerDurationSeconds());
    }

    @Test
    void answerDetailReturnsStructuredDifferenceFields() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.answers.put("a1", answer("a1", "e1", "u1", 80, "已提交", now));
        teaching.exercise = exercise("e1", "c1", now.plusDays(1), "已发布", true);
        teaching.questionPool = List.of(question("q1"));
        teaching.answerItems.put("a1", List.of(new AnswerItem("i1", "a1", "q1", "B",
                0.0, List.of(new DifferenceItem("选项", "第1题", "A", "B", "选项不一致", 0, 1)))));
        teaching.differences.put("a1",
                List.of(new DifferenceItem("选项", "第1题", "A", "B", "选项不一致", 0, 1)));

        AppResult<AnswerDetailView> result = service.answerDetail("cred", "a1");

        assertTrue(result.success());
        DifferenceItemView difference = result.data().differences().get(0);
        assertEquals("选项", difference.type());
        assertEquals("第1题", difference.object());
        assertEquals("A", difference.standardValue());
        assertEquals("B", difference.studentValue());
        assertEquals("选项不一致", difference.note());
        assertEquals(0, difference.startOffset());
        assertEquals(1, difference.endOffset());
        assertEquals(1, result.data().items().get(0).differences().size());
    }

    @Test
    void learningSeparatesAnswerAndMaterialDurations() {
        identity.scope = DataScope.OWN_ANSWERS;
        teaching.materials = List.of(material("m1", "c1"));
        teaching.learningRecords.put("m1", new LearningRecord("u1", "m1", now.minusHours(1), 60));
        teaching.answersByStudent.put("e1", List.of(answer("a1", "e1", "u1", 88, "已提交", now)));
        teaching.savedTiming = new AnswerTiming("a1", now.minusMinutes(2), now, 90);

        AppResult<LearningView> result = service.learning("cred", null, null, null, null);

        assertTrue(result.success());
        assertEquals(60L, result.data().materials().get(0).materialDurationSeconds());
        assertEquals(90L, result.data().answers().get(0).answerDurationSeconds());
    }

    private LearningMaterial material(String id, String classId) {
        return new LearningMaterial(id, "材料" + id, "内容", List.of("kp1"), null, classId,
                "已发布", "t1", now.minusDays(1), "讲义", "v1.2", now.minusHours(2));
    }

    private Exercise exercise(String id, String classId, LocalDateTime deadline, String status) {
        return exercise(id, classId, deadline, status, false);
    }

    private Exercise exercise(String id, String classId, LocalDateTime deadline, String status,
            boolean answersPublished) {
        return new Exercise(id, classId, "t1", "练习" + id, List.of("q1", "q2"), deadline, status,
                now.minusDays(1), "练习说明", true, "v1.2", now.minusDays(1), answersPublished);
    }

    private Question question(String id) {
        return new Question(id, "c1", "t1", "单选", "题干", null, "中", List.of("kp1"), "{}",
                List.of("A", "B"), "A", "v1", 1, "已发布");
    }

    private Question question(String id, String pointId) {
        return new Question(id, "c1", "t1", "单选", "题干", null, "中", List.of(pointId), "{}",
                List.of("A", "B"), "A", "v1", 1, "已发布");
    }

    private Question questionWithDocument(String id, String documentId) {
        return new Question(id, "c1", "t1", "关系标注", "题干", documentId, "中", List.of("kp1"), "{}",
                List.of(), "{\"relation\":[\"S(P1,P2)\"]}", "v1", 1, "已发布");
    }

    private AnswerRecord answer(String id, String exerciseId, String studentId, double score,
                                String status, LocalDateTime submittedAt) {
        return new AnswerRecord(id, exerciseId, studentId, null, "[]", submittedAt, score, status, null, null);
    }

    private static final class FakeDocumentRepository implements DocumentRepository {
        private final Map<String, Document> stored = new HashMap<>();

        @Override
        public String save(Document document) {
            stored.put(document.documentId(), document);
            return document.documentId();
        }

        @Override
        public Optional<Document> findById(String documentId) {
            return Optional.ofNullable(stored.get(documentId));
        }

        @Override
        public Optional<Document> findByCaseNo(String caseNo) {
            return stored.values().stream()
                    .filter(document -> caseNo.equals(document.caseNo())).findFirst();
        }

        @Override
        public PageResult<Document> search(String keyword, com.seii.legal.common.enums.SystemType system,
                                           int page, int size) {
            return new PageResult<>(List.copyOf(stored.values()), stored.size(), page, size);
        }

        @Override
        public void saveCaseInfo(String documentId, CaseInfo caseInfo, boolean autoParsed,
                                 boolean manualEdited, String operatorId, LocalDateTime time) {
        }

        @Override
        public Optional<CaseInfo> findCaseInfo(String documentId) {
            return Optional.empty();
        }

        @Override
        public void saveRangeChange(String documentId, String beforeRange, String afterRange,
                                    String operatorId, LocalDateTime time) {
        }
    }

    private static final class FakeFileRepository implements FileRepository {
        private final Map<String, StoredFile> stored = new HashMap<>();

        @Override
        public String save(String fileName, String format, byte[] content, String uploaderId,
                           LocalDateTime time, String type) {
            String fileId = "f" + (stored.size() + 1);
            stored.put(fileId, new StoredFile(fileId, fileName, format, content, uploaderId, time, type, null));
            return fileId;
        }

        @Override
        public Optional<StoredFile> find(String fileId) {
            return Optional.ofNullable(stored.get(fileId));
        }

        @Override
        public void delete(String fileId) {
            stored.remove(fileId);
        }
    }

    private static final class FakeSessionRepository implements SessionRepository {
        private final Map<String, LoginUser> saved = new HashMap<>();

        @Override
        public String save(LoginUser user) {
            String credential = user.credential() == null || user.credential().isBlank()
                    ? "cred-" + (saved.size() + 1) : user.credential();
            saved.put(credential, new LoginUser(user.accountId(), user.system(), user.identity(),
                    credential, user.expiresAt()));
            return credential;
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
        private final Account account;

        private FakeAccountRepository(Account account) {
            this.account = account;
        }

        @Override
        public Optional<Account> findById(String accountId) {
            return account.accountId().equals(accountId) ? Optional.of(account) : Optional.empty();
        }

        @Override
        public Optional<Account> findByAccount(String login) {
            return account.account().equals(login) ? Optional.of(account) : Optional.empty();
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
            return account.roles();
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
        private Set<IdentityType> roles;
        private DataScope scope;

        private FakeIdentityRule(Set<IdentityType> roles, DataScope scope) {
            this.roles = roles;
            this.scope = scope;
        }

        @Override
        public boolean hasRole(Account account, IdentityType identity) {
            return roles.contains(identity);
        }

        @Override
        public DataScope resolveScope(LoginUser user, String taskId, String classId) {
            return scope;
        }

        @Override
        public boolean isEnabled(Account account) {
            return account.status() == AccountStatus.ENABLED;
        }

        @Override
        public List<IdentityOption> availableIdentities(Account account) {
            return List.of();
        }
    }

    private static final class FakeTeachingAdminRepository implements TeachingAdminRepository {
        private final TeachingClass teachingClass;

        private FakeTeachingAdminRepository(TeachingClass teachingClass) {
            this.teachingClass = teachingClass;
        }

        @Override
        public String saveClass(TeachingClass teachingClass) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<TeachingClass> findClass(String classId) {
            return teachingClass.classId().equals(classId) ? Optional.of(teachingClass) : Optional.empty();
        }

        @Override
        public Optional<TeachingClass> findClassByCode(String classCode) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<TeachingClass> findClasses(String term, String teacherId, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveClassMember(String classId, String studentId, String studentNo,
                                    LocalDateTime joinedAt, String status) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ClassMember> findClassMembers(String classId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void transferClass(String studentId, String fromClassId, String toClassId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveImportRecord(ImportRecord record) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ImportRecord> findImportRecord(String importId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<TeachingClass> findClassByStudentId(String studentId) {
            return Optional.of(teachingClass);
        }

        @Override
        public Optional<Account> findByStudentNo(String studentNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Account> findByTeacherNo(String teacherNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public StudentAccountResult createStudentAccount(String studentNo, String name, String classId) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeTeachingRepository implements TeachingRepository {
        private List<LearningMaterial> materials = List.of();
        private final Map<String, LearningRecord> learningRecords = new HashMap<>();
        private List<Exercise> exercises = List.of();
        private Exercise exercise;
        private List<Question> questionPool = List.of();
        private List<KnowledgePoint> pointPool = List.of();
        private final Map<String, List<AnswerRecord>> answersByStudent = new HashMap<>();
        private final Map<String, AnswerRecord> answers = new HashMap<>();
        private final Map<String, List<DifferenceItem>> differences = new HashMap<>();
        private final Map<String, TeacherFeedback> teacherFeedback = new HashMap<>();
        private LearningStat learningStat;
        private String lastMaterialClassId;
        private String lastMaterialStatus;
        private AnswerRecord savedDraft;
        private AnswerRecord savedAnswer;
        private String saveAnswerId = "a1";
        private Optional<AnswerRecord> answerByRequest = Optional.empty();
        private String lastRequestId;
        private double updatedScore;
        private final Map<String, Double> updatedItemScores = new HashMap<>();
        private List<DifferenceItem> savedDifferences = List.of();
        private List<AnswerItem> savedAnswerItems = List.of();
        private final Map<String, List<AnswerItem>> answerItems = new HashMap<>();
        private List<PointScoreRow> pointScoreRows = List.of();
        private AnswerTiming savedTiming;
        private String lastAnswersStudentId;
        private String lastStatClassId;
        private String lastStatPointId;
        private String lastStatExerciseId;

        @Override
        public String saveKnowledgePoint(KnowledgePoint point) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<KnowledgePoint> findKnowledgePoint(String pointId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteKnowledgePoint(String pointId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<KnowledgePoint> findKnowledgePoints(String teacherId, String category, int page, int size) {
            return new PageResult<>(pointPool, pointPool.size(), page, size);
        }

        @Override
        public String saveMaterial(LearningMaterial material) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<LearningMaterial> findMaterial(String materialId) {
            return materials.stream().filter(item -> item.materialId().equals(materialId)).findFirst();
        }

        @Override
        public void updateMaterialStatus(String materialId, String status, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<LearningMaterial> findMaterials(String classId, String status, int page, int size) {
            lastMaterialClassId = classId;
            lastMaterialStatus = status;
            return new PageResult<>(materials, materials.size(), page, size);
        }

        @Override
        public void saveLearningRecord(LearningRecord record) {
            learningRecords.put(record.materialId(), record);
        }

        @Override
        public Optional<LearningRecord> findLearningRecord(String studentId, String materialId) {
            return Optional.ofNullable(learningRecords.get(materialId));
        }

        @Override
        public String saveQuestion(Question question) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Question> findQuestion(String questionId) {
            return questionPool.stream().filter(item -> item.questionId().equals(questionId)).findFirst();
        }

        @Override
        public int saveQuestionVersion(String questionId, int version, String standardAnswer,
                                       String guideVersion, LocalDateTime effectiveAt) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<QuestionVersion> findQuestionVersion(String questionId, int version) {
            return Optional.empty();
        }

        @Override
        public PageResult<Question> findQuestions(String classId, String pointId, int page, int size) {
            List<Question> found = questionPool.stream()
                    .filter(q -> classId == null || classId.equals(q.classId()))
                    .filter(q -> pointId == null || pointId.isBlank()
                            || (q.pointIds() != null && q.pointIds().contains(pointId)))
                    .toList();
            return new PageResult<>(found, found.size(), page, size);
        }

        @Override
        public String saveExercise(Exercise exercise) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Exercise> findExercise(String exerciseId) {
            if (exercise != null && exercise.exerciseId().equals(exerciseId)) {
                return Optional.of(exercise);
            }
            return exercises.stream().filter(item -> item.exerciseId().equals(exerciseId)).findFirst();
        }

        @Override
        public void updateExerciseStatus(String exerciseId, String status, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateExerciseAnswersPublished(String exerciseId, boolean published,
                String operatorId, LocalDateTime time) {
            if (exercise != null && exercise.exerciseId().equals(exerciseId)) {
                exercise = new Exercise(exercise.exerciseId(), exercise.classId(),
                        exercise.teacherId(), exercise.name(), exercise.questionIds(),
                        exercise.deadline(), exercise.status(), exercise.createdAt(),
                        exercise.description(), exercise.allowRedo(), exercise.guideVersion(),
                        exercise.publishedAt(), published);
            }
        }

        @Override
        public PageResult<Exercise> findExercises(String classId, String status, int page, int size) {
            return new PageResult<>(exercises, exercises.size(), page, size);
        }

        @Override
        public String saveAnswer(AnswerRecord answer, String requestId) {
            savedAnswer = answer;
            lastRequestId = requestId;
            return saveAnswerId;
        }

        @Override
        public void saveAnswerDraft(AnswerRecord draft) {
            savedDraft = draft;
        }

        @Override
        public Optional<AnswerRecord> findAnswerDraft(String studentId, String exerciseId) {
            return Optional.ofNullable(savedDraft);
        }

        @Override
        public void deleteAnswerDraft(String studentId, String exerciseId) {
            savedDraft = null;
        }

        @Override
        public Optional<AnswerRecord> findAnswer(String answerId) {
            return Optional.ofNullable(answers.get(answerId));
        }

        @Override
        public Optional<AnswerRecord> findAnswerByRequest(String studentId, String requestId) {
            return answerByRequest;
        }

        @Override
        public List<AnswerRecord> findAnswers(String studentId, String exerciseId) {
            lastAnswersStudentId = studentId;
            List<AnswerRecord> records = exerciseId == null
                    ? answersByStudent.values().stream()
                            .flatMap(List::stream)
                            .collect(java.util.stream.Collectors.toCollection(ArrayList::new))
                    : new ArrayList<>(answersByStudent.getOrDefault(exerciseId, List.of()));
            records.sort(Comparator.comparing(AnswerRecord::submittedAt,
                    Comparator.nullsLast(Comparator.naturalOrder())).reversed());
            return records;
        }

        @Override
        public void saveAnswerItems(String answerId, List<AnswerItem> items) {
            savedAnswerItems = new ArrayList<>(items);
        }

        @Override
        public List<AnswerItem> findAnswerItems(String answerId) {
            return answerItems.getOrDefault(answerId, List.of());
        }

        @Override
        public List<PointScoreRow> findPointScoreRows(String studentId, String classId,
                String exerciseId, LocalDateTime from, LocalDateTime to) {
            return pointScoreRows;
        }

        @Override
        public void saveAnswerTiming(AnswerTiming timing) {
            savedTiming = timing;
        }

        @Override
        public Optional<AnswerTiming> findAnswerTiming(String answerId) {
            return Optional.ofNullable(savedTiming);
        }

        @Override
        public void updateAnswerStatus(String answerId, String status, String feedback,
                                       String teacherId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateAnswerScore(String answerId, double score) {
            updatedScore = score;
        }

        @Override
        public void updateAnswerItemScore(String answerId, String questionId, double score) {
            updatedItemScores.put(questionId, score);
        }

        @Override
        public void saveDifference(String answerId, List<DifferenceItem> items) {
            savedDifferences = new ArrayList<>(items);
        }

        @Override
        public List<DifferenceItem> findDifferences(String answerId, String questionId) {
            return differences.getOrDefault(answerId, List.of());
        }

        @Override
        public void saveTeacherFeedback(String answerId, String teacherId, String content, LocalDateTime time) {
            teacherFeedback.put(answerId, new TeacherFeedback(answerId, teacherId, content, time));
        }

        @Override
        public Optional<TeacherFeedback> findTeacherFeedback(String answerId) {
            return Optional.ofNullable(teacherFeedback.get(answerId));
        }

        @Override
        public LearningStat findLearningStat(String studentId, String classId, String pointId,
                                             String exerciseId, LocalDateTime from, LocalDateTime to) {
            lastStatClassId = classId;
            lastStatPointId = pointId;
            lastStatExerciseId = exerciseId;
            return learningStat;
        }

        @Override
        public void saveWeakThreshold(String classId, int threshold) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Integer> findWeakThreshold(String classId) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeNotificationService implements NotificationService {
        private final List<String> recipients = new ArrayList<>();

        @Override
        public String sendInApp(String receiverId, String content, String type) {
            recipients.add(receiverId);
            return "n1";
        }

        @Override
        public boolean sendMail(String receiver, String subject, String content) {
            return true;
        }
    }

    private static final class FakeTeachingRule implements TeachingRule {
        private final Map<String, Score> scores = new HashMap<>();
        private double averageResult;
        private String completionResult = "未开始";
        private List<Double> lastScores = List.of();
        private boolean scoreThrows = false;

        @Override
        public boolean uniquePointName(String name, List<KnowledgePoint> points) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> checkMaterialPublish(LearningMaterial material, String guideVersion, String classId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> checkQuestion(String questionType, QuestionVersion version) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int nextVersion(Question question) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Score score(String answerContent, String standardAnswer, String questionType) {
            if (scoreThrows) {
                throw new IllegalStateException("自动比对失败");
            }
            return scores.getOrDefault(answerContent, new Score(0, List.of()));
        }

        @Override
        public double average(List<Double> scores) {
            lastScores = new ArrayList<>(scores);
            return averageResult;
        }

        @Override
        public String completion(List<AnswerRecord> answers) {
            return completionResult;
        }

        @Override
        public KnowledgeStat summarize(List<AnswerRecord> answers, List<String> pointIds) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> weakPoints(KnowledgeStat stat, int threshold) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Question> targetedQuestions(List<String> pointIds, List<Question> pool) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long studyDuration(LocalDateTime first, LocalDateTime last, List<LocalDateTime> leaves) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeTaskRule implements TaskRule {
        private boolean canSubmitResult = true;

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
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskStatus nextStatus(TaskStatus current, TaskAction action) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskProgress progress(String taskId, List<Submission> submissions) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean canSubmit(LocalDateTime deadline, LocalDateTime now) {
            return canSubmitResult;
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
}
