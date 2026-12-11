package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.*;
import com.seii.legal.common.security.AccountPasswords;
import com.seii.legal.data.entity.*;
import com.seii.legal.data.repository.*;
import java.time.LocalDateTime;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "LEGAL_TEST_JDBC_URL", matches = ".+")
class RepositoryWorkflowTest {
    @EnableTransactionManagement
    static class Transactions {}

    private static AnnotationConfigApplicationContext context;
    private static final LocalDateTime NOW = LocalDateTime.now().withNano(0);
    private static final Role STUDENT = new Role("STUDENT", "学生", SystemType.TEACHING);

    @BeforeAll
    static void setup() {
        DataSource source = MysqlTestSchema.source();
        context = new AnnotationConfigApplicationContext();
        context.registerBean(JdbcTemplate.class, () -> new JdbcTemplate(source));
        context.registerBean(DataSourceTransactionManager.class, () -> new DataSourceTransactionManager(source));
        context.register(Transactions.class, JdbcAccountRepository.class, JdbcSessionRepository.class,
                JdbcApplicationRepository.class, JdbcTeachingAdminRepository.class, JdbcDocumentRepository.class,
                JdbcAdjudicationRepository.class, JdbcTaskRepository.class, JdbcAnnotationRepository.class);
        context.refresh();
    }

    @AfterAll
    static void close() {
        if (context != null) context.close();
    }

    @Test
    void sessionsExpireAndDisableRevokesTokensEvenAfterReactivation() {
        var accounts = context.getBean(AccountRepository.class);
        var sessions = context.getBean(SessionRepository.class);
        Account account = new Account(null, "session-user", "a-password", "王", "法学院", AccountStatus.ENABLED, List.of(STUDENT));
        String id = accounts.save(account);
        assertThrows(DataConflictException.class, () -> accounts.save(account));
        String verifier = accounts.findByAccount(account.account()).orElseThrow().password();
        assertNotEquals(account.password(), verifier);
        assertTrue(AccountPasswords.matches(verifier, account.password()));
        assertFalse(AccountPasswords.matches(verifier, verifier));
        assertEquals(1, accounts.search("session-user", 1, 1).total());
        assertEquals(0, accounts.search("session-user", IdentityType.TEACHER, 1, 1).total());
        assertEquals(1, accounts.search("session-user", IdentityType.STUDENT, 1, 1).total());
        LocalDateTime expiry = NOW.plusDays(1);
        String token = sessions.save(new LoginUser(id, null, null, null, expiry));
        assertNull(sessions.findByCredential(token).orElseThrow().identity());
        var selected = new LoginUser(id, SystemType.TEACHING, IdentityType.STUDENT, token, expiry);
        assertThrows(DataConflictException.class, () -> sessions.save(
                new LoginUser(id, SystemType.ADMIN, IdentityType.ADMIN, token, expiry)));
        assertEquals(token, sessions.save(selected));
        assertEquals(selected, sessions.findByCredential(token).orElseThrow());
        accounts.saveRoles(id, List.of(STUDENT), "admin", NOW);
        assertEquals(List.of(STUDENT), accounts.findRoles(id));
        assertThrows(DataConflictException.class, () -> accounts.saveRoles(id, List.of(), "admin", NOW));
        accounts.saveChangeLog(new AccountChangeLog(id, List.of(STUDENT), List.of(STUDENT),
                AccountStatus.ENABLED, AccountStatus.DISABLED, "admin", NOW));
        accounts.updateStatus(id, AccountStatus.DISABLED, "admin", NOW);
        assertThrows(DataConflictException.class, () -> sessions.save(selected));
        accounts.updateStatus(id, AccountStatus.ENABLED, "admin", NOW);
        assertTrue(sessions.findByCredential(token).isEmpty());
        assertThrows(DataConflictException.class, () -> sessions.save(selected));
        String expired = sessions.save(new LoginUser(id, null, null, null, NOW.minusHours(1)));
        assertTrue(sessions.findByCredential(expired).isEmpty());
        sessions.delete(expired);
    }

    @Test
    void passwordResetRotatesHashAndRevokesSessions() {
        var accounts = context.getBean(AccountRepository.class);
        var sessions = context.getBean(SessionRepository.class);
        String id = accounts.save(new Account(null, "reset-user", "old-pass", "王", "法学院",
                AccountStatus.ENABLED, List.of(STUDENT)));
        String token = sessions.save(new LoginUser(id, SystemType.TEACHING, IdentityType.STUDENT,
                null, NOW.plusDays(1)));
        accounts.updatePassword(id, "temp-pass-1", "admin", NOW);
        String verifier = accounts.findByAccount("reset-user").orElseThrow().password();
        assertTrue(AccountPasswords.matches(verifier, "temp-pass-1"));
        assertFalse(AccountPasswords.matches(verifier, "old-pass"));
        assertTrue(sessions.findByCredential(token).isEmpty());
    }

    @Test
    void approvalsAreScopedAndOnlyOneDecisionIsAccepted() {
        var apps = context.getBean(ApplicationRepository.class);
        String id = apps.save(new AccountApplication(null, "apply-user", "secret", "李", "学校", SystemType.TEACHING,
                IdentityType.TEACHER, ApplicationStatus.PENDING, NOW, null, null, "申请"));
        assertTrue(apps.findPending(IdentityType.ANNOTATOR, null, 1, 10).records().isEmpty());
        assertTrue(apps.findPending(IdentityType.TEACHING_ADMIN, SystemType.ANNOTATION, 1, 10).records().isEmpty());
        var summary = apps.findPending(IdentityType.TEACHING_ADMIN, null, 1, 10).records().get(0);
        assertEquals(id, summary.applicationId());
        assertNull(summary.password());
        apps.updateStatus(id, ApplicationStatus.APPROVED, "admin", NOW, "通过");
        apps.saveApproval(new ApprovalRecord(null, id, "APPROVE", "admin", NOW, "通过"));
        assertThrows(DataConflictException.class, () -> apps.updateStatus(id, ApplicationStatus.REJECTED, "other", NOW, null));
        assertEquals(ApplicationStatus.APPROVED, apps.findById(id).orElseThrow().status());
        assertTrue(apps.findPending(IdentityType.ADMIN, null, 1, 10).records().isEmpty());
    }

    @Test
    void rosterRetriesReuseIdsAndFailedTransfersRollBack() {
        var classes = context.getBean(TeachingAdminRepository.class);
        var accounts = context.getBean(AccountRepository.class);
        String teacher = accounts.save(new Account(null, "teacher-1", null, "教师", null, AccountStatus.ENABLED,
                List.of(new Role("TEACHER", "老师", SystemType.TEACHING))));
        assertEquals(teacher, classes.findByTeacherNo("teacher-1").orElseThrow().accountId());
        assertTrue(classes.findByStudentNo("teacher-1").isEmpty());
        var first = new TeachingClass(null, "A", "一班", teacher, "秋", NOW);
        String a = classes.saveClass(first);
        assertEquals(a, classes.saveClass(first));
        String b = classes.saveClass(new TeachingClass(null, "B", "二班", teacher, "秋", NOW));
        assertEquals("一班", classes.findClass(a).orElseThrow().name());
        assertEquals(a, classes.findClassByCode("A").orElseThrow().classId());
        assertEquals(2, classes.findClasses("秋", teacher, 2, 1).total());
        StudentAccountResult student = classes.createStudentAccount("stu-1", "学生", a);
        String id = student.accountId();
        assertTrue(AccountPasswords.matches(classes.findByStudentNo("stu-1").orElseThrow().password(), student.initialPassword()));
        assertEquals(new StudentAccountResult(id, null, null, false), classes.createStudentAccount("stu-1", "学生", a));
        classes.saveClassMember(a, id, "stu-1", NOW, "ACTIVE");
        LocalDateTime later = NOW.plusDays(1);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> classes.transferClass(id, a, "missing", later));
        assertEquals(a, classes.findClassByStudentId(id).orElseThrow().classId());
        classes.transferClass(id, a, b, later);
        classes.transferClass(id, a, b, later);
        assertTrue(classes.findClassMembers(a).isEmpty());
        assertEquals(id, classes.findClassMembers(b).get(0).studentId());
        classes.removeClassMember(id, later.plusDays(1));
        assertTrue(classes.findClassMembers(b).isEmpty());
        assertTrue(classes.findClassByStudentId(id).isEmpty());
        var failures = List.of(new ImportRow(2, "A", null, null, null, List.of("缺少学号")));
        String batch = classes.saveImportRecord(new ImportRecord(null, teacher, NOW, 2, 1, failures,
                "source-file", "result-file"));
        assertEquals(failures, classes.findImportRecord(batch).orElseThrow().failures());
        assertEquals("source-file", classes.findImportRecord(batch).orElseThrow().fileId());
        assertEquals("result-file", classes.findImportRecord(batch).orElseThrow().resultFileId());
    }

    @Test
    void documentDuplicatesReturnOriginalAndRangeHistoryRejectsStaleEdits() {
        var docs = context.getBean(DocumentRepository.class);
        var document = new Document(null, "案例《甲》", "001", "判决", "正文", null, "manager", NOW,
                "全文", SystemType.ANNOTATION, "本院认为", "10,20");
        String id = docs.save(document);
        assertEquals(id, assertThrows(DuplicateDocumentException.class, () -> docs.save(document)).existing().documentId());
        assertEquals("正文", docs.findById(id).orElseThrow().content());
        assertEquals("本院认为", docs.findById(id).orElseThrow().reasonText());
        assertEquals("10,20", docs.findById(id).orElseThrow().annotationRange());
        assertEquals(id, docs.findByCaseNo("001").orElseThrow().documentId());
        assertEquals(1, docs.search("《甲》", null, 1, 10).total());
        assertEquals(0, docs.search("《甲》", SystemType.TEACHING, 1, 10).total());
        var info = new CaseInfo(id, "001-修正", "法院", "高级", "二审", "2026-12-01", "民事", "案由",
                "判决", "民事案件", "案例甲", "2026-12-02", "存-1", "《民法典》", "争点", "要旨",
                false, true, "manager", NOW);
        docs.saveCaseInfo(id, info, false, true, "manager", NOW);
        assertEquals(info, docs.findCaseInfo(id).orElseThrow());
        assertTrue(docs.findByCaseNo("001").isEmpty());
        docs.saveRangeChange(id, "全文", "理由", "manager", NOW);
        assertThrows(DataConflictException.class, () -> docs.saveRangeChange(id, "全文", "其他", "manager", NOW));
        assertEquals("理由", docs.findById(id).orElseThrow().scope());
    }

    @Test
    void expertQuestionLifecycleIsRoundScopedAndIdempotent() {
        var judge = context.getBean(AdjudicationRepository.class);
        var tasks = context.getBean(TaskRepository.class);
        String task = tasks.save(new AnnotationTask(null, SystemType.ANNOTATION, "专家任务", "", NOW, "g",
                List.of("adoc", "bdoc"), List.of("one", "two"), "arb3", TaskStatus.STRUCTURED_PENDING,
                true, "manager3", NOW, null));
        String first = tasks.saveRound(new TaskRound(null, task, "adoc", RoundType.STRUCTURED, 1, "OPEN", NOW, null));
        String second = tasks.saveRound(new TaskRound(null, task, "bdoc", RoundType.STRUCTURED, 1, "OPEN", NOW, null));

        ExpertQuestion question = new ExpertQuestion(null, task, "adoc", "i-0-2", "expert-k3", "依据？",
                QuestionStatus.PENDING, NOW, null, first, 0, 2, "甲乙", "专家任务", "文书标题", "指南3.2");
        String firstId = judge.saveExpertQuestion(question);
        ExpertQuestion saved = judge.findExpertQuestion(firstId).orElseThrow();
        assertEquals(first, saved.roundId());
        assertEquals(0, saved.conflictStart());
        assertEquals(2, saved.conflictEnd());
        assertEquals("甲乙", saved.conflictText());
        assertEquals("专家任务", saved.taskNameSnapshot());
        assertEquals("文书标题", saved.documentTitleSnapshot());
        assertEquals("指南3.2", saved.guideClause());

        // 同一轮次同一冲突只允许一个 PENDING，重复提问被唯一索引拦下。
        assertThrows(DataConflictException.class, () -> judge.saveExpertQuestion(question));
        assertEquals(firstId, judge.findPendingExpertQuestionByRound(first, "i-0-2").orElseThrow().questionId());

        // 另一个轮次的同一冲突键互不影响。
        ExpertQuestion otherRound = new ExpertQuestion(null, task, "bdoc", "i-0-2", "expert-k3", "再问",
                QuestionStatus.PENDING, NOW, null, second, 0, 2, "甲乙", null, null, null);
        String otherId = judge.saveExpertQuestion(otherRound);
        assertEquals(otherId, judge.findPendingExpertQuestionByRound(second, "i-0-2").orElseThrow().questionId());

        // 已回复的问题进入终态，同一轮次可以再次提问并生成新问题。
        judge.saveExpertReply(new ExpertReply(null, firstId, "expert-k3", "答复", NOW));
        String againId = judge.saveExpertQuestion(question);
        assertNotEquals(firstId, againId);
        assertEquals(againId, judge.findPendingExpertQuestionByRound(first, "i-0-2").orElseThrow().questionId());
        assertEquals(2, judge.findExpertQuestionsByRound(first).size());
        // 新数据都带 round_id，不再命中迁移前的历史回退查询。
        assertTrue(judge.findPendingExpertQuestion(task, "i-0-2").isEmpty());
    }

    @Test
    void adjudicationProgressAndRoundHistory() {
        var judge = context.getBean(AdjudicationRepository.class);
        var tasks = context.getBean(TaskRepository.class);
        var annotations = context.getBean(AnnotationRepository.class);
        String task = tasks.save(new AnnotationTask(null, SystemType.ANNOTATION, "裁定任务", "", NOW, "g",
                List.of("adoc"), List.of("one","two"), "arb2", TaskStatus.STRUCTURED_PENDING, true, "manager2", NOW, null));
        String round = tasks.saveRound(new TaskRound(null, task, "adoc", RoundType.STRUCTURED, 1, "OPEN", NOW, null));
        annotations.saveSubmission(new Submission(null, task, "adoc", RoundType.STRUCTURED, round, "one", NOW, "g", "{}",
                SubmissionStatus.SUBMITTED, null), "submit");
        String question = judge.saveExpertQuestion(new ExpertQuestion(null, task, "adoc", "c", "expert", "依据？",
                QuestionStatus.PENDING, NOW, null));
        assertEquals(question, judge.findExpertQuestions("expert", QuestionStatus.PENDING, 1, 2).records().get(0).questionId());
        assertEquals(question, judge.findExpertQuestionsByTask(task, QuestionStatus.PENDING).get(0).questionId());
        assertEquals(question, judge.findPendingExpertQuestion(task, "c").orElseThrow().questionId());
        String reply = judge.saveExpertReply(new ExpertReply(null, question, "expert", "答复", NOW));
        assertEquals(reply, judge.findExpertReply(reply).orElseThrow().replyId());
        assertEquals(NOW, judge.findExpertQuestion(question).orElseThrow().repliedAt());
        assertTrue(judge.findPendingExpertQuestion(task, "c").isEmpty());
        judge.updateQuestionStatus(question, QuestionStatus.NEED_MORE);
        assertEquals(QuestionStatus.NEED_MORE, judge.findExpertQuestion(question).orElseThrow().status());
        String decision = judge.saveDecision(new AdjudicationRecord(null, task, "adoc", RoundType.STRUCTURED, round,
                "c", "标签", "第一段", "A", "B", "裁定", "A", "arb2", NOW, null, null, null, "理由", reply));
        assertEquals(decision, judge.findDecisions(task, "adoc", RoundType.STRUCTURED).get(0).decisionId());
        // 专家回复后回到同一冲突重新裁定：更新旧记录而不是新增（round_id+conflict_id 唯一）。
        judge.updateDecision(new AdjudicationRecord(decision, task, "adoc", RoundType.STRUCTURED, round,
                "c", "标签", "第一段", "B", "A", "专家意见", "B", "arb2", NOW.plusMinutes(1),
                null, null, null, "采纳专家意见", reply));
        var updated = judge.findDecisions(task, "adoc", RoundType.STRUCTURED);
        assertEquals(1, updated.size());
        assertEquals("B", updated.get(0).result());
        assertEquals("采纳专家意见", updated.get(0).reason());
        assertEquals(reply, updated.get(0).expertReplyId());
        String cut = annotations.saveCutVersion(new CutVersion(null, task, "adoc", null, RoundType.STRUCTURED, round, List.of(), List.of(), NOW));
        String elem = annotations.saveElements(cut, List.of());
        String rel = annotations.saveRelations(elem, List.of());
        String diagram = annotations.saveDiagram(new Diagram(null, rel, List.of(), List.of(), "{}", 1, "OPEN", "one", NOW));
        judge.saveDiagramReview(new DiagramReview(null, task, "adoc", diagram, "arb2", NOW, "通过", List.of()));
        assertEquals(diagram, judge.findDiagramReviews(task, "adoc").get(0).diagramId());
        assertEquals(diagram, annotations.findDiagramByRound(round, null).orElseThrow().diagramId());
        var version = new FinalVersion(null, task, "adoc", round, VersionType.FINAL, cut, elem, rel, diagram, "g", "arb2", NOW, "CONFIRMED");
        String finalId = judge.saveFinalVersion(version);
        assertThrows(DataConflictException.class, () -> judge.saveFinalVersion(version));
        assertEquals(finalId, judge.findFinalVersion(task, "adoc").orElseThrow().finalVersionId());
        assertEquals(finalId, judge.findFinalVersion(task, "adoc", VersionType.FINAL).orElseThrow().finalVersionId());
        judge.confirmTask(task, "arb2", NOW);
        assertEquals(TaskStatus.CONFIRMED, tasks.findById(task).orElseThrow().status());
        assertEquals(new TaskProgress(2, 1, 1, 1, 1, 0), tasks.findProgress(task));
        tasks.closeRound(round, NOW);
        assertTrue(judge.findDecisions(task, "adoc", RoundType.STRUCTURED).isEmpty());
        assertTrue(judge.findFinalVersion(task, "adoc").isEmpty());
        assertEquals(decision, judge.findDecisionsByRound(round).get(0).decisionId());
        assertEquals(finalId, judge.findFinalVersionByRound(round, VersionType.FINAL).orElseThrow().finalVersionId());
    }

    @Test
    void draftTaskDeleteRemovesRoundsAndMultiDocumentRoundsCoexist() {
        var tasks = context.getBean(TaskRepository.class);
        String taskId = tasks.save(new AnnotationTask(null, SystemType.ANNOTATION, "草稿任务", "", NOW,
                "g", List.of("doc-a", "doc-b"), List.of("one"), "arb", TaskStatus.DRAFT, true,
                "manager", null, null));
        tasks.saveRound(new TaskRound(null, taskId, "doc-a", RoundType.CUTTING, 1, "OPEN", NOW, null));
        tasks.saveRound(new TaskRound(null, taskId, "doc-b", RoundType.CUTTING, 1, "OPEN", NOW, null));
        assertTrue(tasks.findCurrentRound(taskId, "doc-a", RoundType.CUTTING).isPresent());
        assertTrue(tasks.findCurrentRound(taskId, "doc-b", RoundType.CUTTING).isPresent());

        tasks.delete(taskId);

        assertTrue(tasks.findById(taskId).isEmpty());
        assertTrue(tasks.findRounds(taskId, "doc-a").isEmpty());
        assertTrue(tasks.findRounds(taskId, "doc-b").isEmpty());
    }

    @Test
    void taskWorkflowPersistsAndNullDefaultsToFull() {
        var tasks = context.getBean(TaskRepository.class);
        var jdbc = context.getBean(JdbcTemplate.class);
        TaskWorkflow workflow = TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, false);
        String taskId = tasks.save(new AnnotationTask(null, SystemType.ANNOTATION, "流程任务", "", NOW,
                "g", List.of("wdoc"), List.of("one"), "arb-w", TaskStatus.DRAFT, true,
                "mgr-w", null, null, workflow));
        assertEquals(workflow, tasks.findById(taskId).orElseThrow().workflow());

        jdbc.update("UPDATE annotation_task SET workflow = NULL WHERE task_id = ?", taskId);
        assertEquals(TaskWorkflow.full(), tasks.findById(taskId).orElseThrow().workflow());

        TaskWorkflow light = TaskWorkflow.preset(TaskWorkflow.LIGHT, true);
        tasks.update(taskId, new AnnotationTask(taskId, SystemType.ANNOTATION, "流程任务", "",
                NOW, "g", List.of("wdoc"), List.of("one"), "arb-w", TaskStatus.DRAFT, true,
                "mgr-w", null, null, light), "mgr-w", NOW);
        assertEquals(light, tasks.findById(taskId).orElseThrow().workflow());
    }
}
