package com.seii.legal.function.service;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.data.entity.AccountChangeLog;
import com.seii.legal.data.entity.ApprovalRecord;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.ImportRecord;
import com.seii.legal.data.entity.ImportRow;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.StudentAccountResult;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.ApplicationRepository;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.function.dto.teachingadmin.AccountQuery;
import com.seii.legal.function.dto.teachingadmin.AccountView;
import com.seii.legal.function.dto.teachingadmin.ApplicationQuery;
import com.seii.legal.function.dto.teachingadmin.ApplicationView;
import com.seii.legal.function.dto.teachingadmin.ClassQuery;
import com.seii.legal.function.dto.teachingadmin.ClassView;
import com.seii.legal.function.dto.teachingadmin.ClassMembersView;
import com.seii.legal.function.dto.teachingadmin.ImportCommand;
import com.seii.legal.function.dto.teachingadmin.ImportPreviewResult;
import com.seii.legal.function.dto.teachingadmin.ImportResult;
import com.seii.legal.function.dto.teachingadmin.ImportResultView;
import com.seii.legal.function.dto.teachingadmin.ReviewCommand;
import com.seii.legal.function.dto.teachingadmin.ResetPasswordCommand;
import com.seii.legal.function.dto.teachingadmin.ResetPasswordResult;
import com.seii.legal.function.dto.teachingadmin.ProvisionedAccountResult;
import com.seii.legal.common.xlsx.XlsxSheetWriter;
import com.seii.legal.rule.identity.AccountRule;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.notification.NotificationService;
import com.seii.legal.rule.teaching.TeachingAdminRule;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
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

class TeachingAdminAppServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 10, 0);

    private FakeSessionRepository sessions;
    private FakeAccountRepository accounts;
    private FakeApplicationRepository applications;
    private FakeTeachingAdminRepository teaching;
    private FakeFileRepository files;
    private FakeIdentityRule identities;
    private FakeAccountRule accountRule;
    private FakeTeachingAdminRule teachingRule;
    private FakeNotificationService notifications;
    private TeachingAdminAppService service;

    @BeforeEach
    void setUp() {
        sessions = new FakeSessionRepository();
        accounts = new FakeAccountRepository();
        applications = new FakeApplicationRepository();
        teaching = new FakeTeachingAdminRepository();
        files = new FakeFileRepository();
        identities = new FakeIdentityRule();
        accountRule = new FakeAccountRule();
        teachingRule = new FakeTeachingAdminRule();
        notifications = new FakeNotificationService();
        service = new TeachingAdminAppService(sessions, accounts, applications, teaching,
                files, identities, accountRule, teachingRule, notifications);
        sessions.saved.put("cred", new LoginUser("ta1", SystemType.TEACHING, IdentityType.TEACHING_ADMIN,
                "cred", NOW.plusHours(1)));
        accounts.accounts.put("ta1", account("ta1", "admin", "教学管理员", AccountStatus.ENABLED,
                new Role("TEACHING_ADMIN", "教学管理员", SystemType.TEACHING)));
        identities.scope = DataScope.TEACHING_ACCOUNTS;
    }

    @Test
    void importRejectsNonTeachingAdmin() {
        sessions.saved.put("cred", new LoginUser("ta1", SystemType.TEACHING, IdentityType.TEACHER,
                "cred", NOW.plusHours(1)));
        files.files.put("f1", xlsxFile("classes.xlsx", "法学2501,法学2501班,2026秋,T001,S001,张三"));

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertFalse(result.success());
        assertEquals("只有教学管理员可以导入班级和学生名单", result.message());
        assertTrue(teaching.savedClasses.isEmpty());
    }

    @Test
    void importRejectsOutsideTeachingAccountsScope() {
        identities.scope = DataScope.ALL_TASKS;
        files.files.put("f1", xlsxFile("classes.xlsx", "法学2501,法学2501班,2026秋,T001,S001,张三"));

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertFalse(result.success());
        assertEquals("当前身份不能查看教学账号", result.message());
        assertTrue(teaching.savedClasses.isEmpty());
    }

    @Test
    void importCreatesClassesAccountsAndMembers() {
        files.files.put("f1", xlsxFile("classes.xlsx",
                "法学2501,法学2501班,2026秋,T001,S001,张三",
                "法学2501,法学2501班,2026秋,T001,S002,李四",
                "法学2502,法学2502班,2026秋,T002,S003,王五"));
        accounts.accounts.put("teacher1", account("teacher1", "t001", "赵老师", AccountStatus.ENABLED,
                new Role("TEACHER", "教师", SystemType.TEACHING)));
        accounts.teachersByNo.put("T001", accounts.accounts.get("teacher1"));
        accounts.teachersByNo.put("T002", account("teacher2", "t002", "钱老师", AccountStatus.ENABLED,
                new Role("TEACHER", "教师", SystemType.TEACHING)));
        teachingRule.teacherIds.put("T001", "teacher1");
        teachingRule.teacherIds.put("T002", "teacher2");

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        ImportResult view = result.data();
        assertEquals(2, view.classCount());
        assertEquals(3, view.studentCount());
        assertTrue(view.missingRows().isEmpty());
        assertTrue(view.duplicateStudentNos().isEmpty());
        assertTrue(view.unmatchedTeachers().isEmpty());
        assertEquals(3, view.createdStudents().size());
        assertEquals("S001", view.createdStudents().get(0).studentNo());
        assertEquals("张三", view.createdStudents().get(0).name());
        assertEquals("init", view.createdStudents().get(0).initialPassword());
        assertEquals(2, teaching.savedClasses.size());
        assertEquals("法学2501", teaching.savedClasses.get(0).classCode());
        assertEquals("法学2501班", teaching.savedClasses.get(0).name());
        assertEquals("2026秋", teaching.savedClasses.get(0).term());
        assertEquals(3, teaching.createdStudents.size());
        assertEquals(3, teaching.members.size());
        assertEquals(List.of("S001", "S002", "S003"), teaching.createdStudents);
        ImportRecord record = teaching.importRecords.get(view.importId());
        assertNotNull(record);
        assertEquals(2, record.classCount());
        assertEquals(3, record.studentCount());
        assertEquals("ta1", record.operatorId());
        assertEquals("f1", record.fileId());
        assertEquals("f1", record.resultFileId());
    }

    @Test
    void importReportsMissingAndDuplicateRowsButImportsValidOnes() {
        files.files.put("f1", xlsxFile("classes.xlsx",
                "法学2501,法学2501班,2026秋,T001,S001,张三",
                "法学2501,法学2501班,2026秋,T001,,李四",
                "法学2501,法学2501班,2026秋,T001,S001,王五"));
        accounts.teachersByNo.put("T001", account("teacher1", "t001", "赵老师", AccountStatus.ENABLED,
                new Role("TEACHER", "教师", SystemType.TEACHING)));
        teachingRule.teacherIds.put("T001", "teacher1");
        teachingRule.rejectBlankStudentNo = true;

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        ImportResult view = result.data();
        assertEquals(1, view.studentCount());
        assertEquals(1, view.classCount());
        assertEquals(1, view.missingRows().size());
        assertEquals(3, view.missingRows().get(0).row());
        assertEquals(List.of("S001"), view.duplicateStudentNos());
        assertEquals(List.of("S001"), teaching.createdStudents);
        assertEquals(1, teaching.members.size());
    }

    @Test
    void importReportsUnmatchedTeachers() {
        files.files.put("f1", xlsxFile("classes.xlsx", "法学2501,法学2501班,2026秋,T999,S001,张三"));
        accounts.teachersByNo.put("T999", account("teacher9", "t999", "孙老师", AccountStatus.ENABLED,
                new Role("TEACHER", "教师", SystemType.TEACHING)));

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        assertEquals(List.of("T999"), result.data().unmatchedTeachers());
        // 教师工号未匹配的行不可导入，避免生成 teacher_id 为空的孤儿班级。
        assertEquals(0, result.data().studentCount());
        assertTrue(teaching.savedClasses.isEmpty());
    }

    @Test
    void importUsesClassNameAndTermFromWorkbook() {
        files.files.put("f1", xlsxFile("classes.xlsx", "测试2601,测试2601班,2026-2027-1,T001,2026001,张三"));
        accounts.teachersByNo.put("T001", account("teacher1", "t001", "赵老师", AccountStatus.ENABLED,
                new Role("TEACHER", "教师", SystemType.TEACHING)));
        teachingRule.teacherIds.put("T001", "teacher1");

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        assertEquals(1, teaching.savedClasses.size());
        TeachingClass saved = teaching.savedClasses.get(0);
        assertEquals("测试2601", saved.classCode());
        assertEquals("测试2601班", saved.name());
        assertEquals("2026-2027-1", saved.term());
        assertEquals("teacher1", saved.teacherId());
        assertEquals(List.of("2026001"), teaching.createdStudents);
    }

    @Test
    void importUpdatesExistingClassMetadataFromWorkbook() {
        teaching.classes.put("c1", new TeachingClass("c1", "测试2601", "测试2601", "teacher9", null, NOW));
        files.files.put("f1", xlsxFile("classes.xlsx", "测试2601,测试2601班,2026-2027-1,,2026001,张三"));

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        TeachingClass saved = teaching.savedClasses.get(0);
        assertEquals("c1", saved.classId());
        assertEquals("测试2601班", saved.name());
        assertEquals("2026-2027-1", saved.term());
        assertEquals("teacher9", saved.teacherId());
    }

    @Test
    void previewReportsCountsAndRowsWithoutWriting() {
        files.files.put("f1", xlsxFile("classes.xlsx",
                "测试2601,测试2601班,2026-2027-1,T001,2026001,张三",
                "测试2601,测试2601班,2026-2027-1,T001,2026001,李四",
                "测试2601,测试2601班,2026-2027-1,T001,,李四",
                "测试2601,测试2601班,2026-2027-1,T999,2026003,王五"));
        teachingRule.teacherIds.put("T001", "teacher1");
        teachingRule.rejectBlankStudentNo = true;

        AppResult<ImportPreviewResult> result = service.previewImport("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        ImportPreviewResult preview = result.data();
        assertEquals(1, preview.classCount());
        assertEquals(1, preview.studentCount());
        assertEquals(3, preview.failedRowCount());
        assertEquals(List.of("2026001"), preview.duplicateStudentNos());
        assertEquals(2, preview.missingRows().size());
        assertEquals(4, preview.missingRows().get(0).row());
        assertEquals(List.of("T999"), preview.unmatchedTeachers());
        assertEquals(1, preview.unmatchedTeacherRows().size());
        assertEquals(5, preview.unmatchedTeacherRows().get(0).row());
        assertEquals(4, preview.rows().size());
        assertTrue(preview.rows().get(0).valid());
        assertFalse(preview.rows().get(1).valid());
        assertEquals("学号重复", preview.rows().get(1).reason());
        assertFalse(preview.rows().get(3).valid());
        assertTrue(teaching.savedClasses.isEmpty());
        assertTrue(teaching.createdStudents.isEmpty());
        assertTrue(teaching.importRecords.isEmpty());
    }

    @Test
    void importRejectsPlainTextFileWithBusinessMessage() {
        files.files.put("f1", new StoredFile("f1", "classes.csv", "csv",
                "班级编号,班级名称,学期,学生学号,学生姓名\n测试2601,测试2601班,2026-2027-1,2026001,张三"
                        .getBytes(StandardCharsets.UTF_8), "ta1", NOW, "CLASS_IMPORT", null));

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertFalse(result.success());
        assertTrue(result.message().contains(".xlsx"));
        assertTrue(teaching.savedClasses.isEmpty());
    }

    @Test
    void importReportsMissingColumnsWithBusinessMessage() {
        files.files.put("f1", new StoredFile("f1", "classes.xlsx", "xlsx",
                XlsxSheetWriter.write("名单", List.of(
                        List.of("班级编号", "学生学号", "学生姓名"),
                        List.of("测试2601", "2026001", "张三"))),
                "ta1", NOW, "CLASS_IMPORT", null));

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertFalse(result.success());
        assertTrue(result.message().startsWith("Excel 缺少必要列："));
        assertTrue(result.message().contains("班级名称"));
        assertTrue(result.message().contains("学期"));
        assertTrue(teaching.savedClasses.isEmpty());
    }

    @Test
    void importReportsMissingClassNameAndTermPerRow() {
        files.files.put("f1", xlsxFile("classes.xlsx", "测试2601,,,T001,2026001,张三"));

        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        assertEquals(0, result.data().classCount());
        assertEquals(0, result.data().studentCount());
        assertEquals(1, result.data().missingRows().size());
        assertTrue(result.data().missingRows().get(0).reason().contains("缺少班级名称"));
        assertTrue(result.data().missingRows().get(0).reason().contains("缺少学期"));
        assertTrue(teaching.savedClasses.isEmpty());
        assertTrue(teaching.createdStudents.isEmpty());
    }

    @Test
    void importFailsWhenFileMissing() {
        AppResult<ImportResult> result = service.importClasses("cred", new ImportCommand("missing"));

        assertFalse(result.success());
        assertEquals("导入文件不存在", result.message());
        assertTrue(teaching.savedClasses.isEmpty());
    }

    @Test
    void importResultReturnsSummary() {
        teaching.importRecords.put("imp-1", new ImportRecord("imp-1", "ta1", NOW, 2, 3,
                List.of(new ImportRow(5, "法学2501", "S009", "周八", "T001", List.of("缺少姓名"))),
                "f1", "rf1"));

        AppResult<ImportResultView> result = service.importResult("cred", "imp-1");

        assertTrue(result.success());
        ImportResultView view = result.data();
        assertEquals(2, view.successClasses());
        assertEquals(3, view.successStudents());
        assertEquals(1, view.failedRows().size());
        assertEquals(5, view.failedRows().get(0).row());
        assertEquals("缺少姓名", view.failedRows().get(0).reason());
        assertEquals("/app/file/rf1", view.downloadUrl());
    }

    @Test
    void importResultOmitsDownloadUrlWhenNoResultFile() {
        teaching.importRecords.put("imp-2", new ImportRecord("imp-2", "ta1", NOW, 0, 0,
                List.of(), "f1", null));

        AppResult<ImportResultView> result = service.importResult("cred", "imp-2");

        assertTrue(result.success());
        assertNull(result.data().downloadUrl());
    }

    @Test
    void importResultFailsWhenRecordMissing() {
        AppResult<ImportResultView> result = service.importResult("cred", "missing");

        assertFalse(result.success());
        assertEquals("导入记录不存在", result.message());
    }

    @Test
    void listClassesMapsTeacherNameAndStudentCount() {
        TeachingClass teachingClass = new TeachingClass("c1", "法学2501", "法学2501班", "teacher1", "2026秋", NOW);
        teaching.classes.put("c1", teachingClass);
        accounts.accounts.put("teacher1", account("teacher1", "t001", "赵老师", AccountStatus.ENABLED,
                new Role("TEACHER", "教师", SystemType.TEACHING)));
        teaching.classMemberMap.put("c1", List.of(
                new ClassMember("c1", "s1", "S001", NOW, "ACTIVE"),
                new ClassMember("c1", "s2", "S002", NOW, "ACTIVE")));
        teaching.classPage = new PageResult<>(List.of(teachingClass), 1, 1, 20);

        AppResult<PageResult<ClassView>> result = service.listClasses("cred",
                new ClassQuery("2026秋", "teacher1", 1, 20));

        assertTrue(result.success());
        assertEquals(1, result.data().total());
        ClassView view = result.data().records().get(0);
        assertEquals("c1", view.id());
        assertEquals("法学2501", view.code());
        assertEquals("赵老师", view.teacher());
        assertEquals(2, view.studentCount());
        assertEquals("2026秋", teaching.lastClassTerm);
        assertEquals("teacher1", teaching.lastClassTeacher);
    }

    @Test
    void listAccountsMapsIdentityAndClassAndFiltersByClass() {
        Account student = account("s1", "s001", "张三", AccountStatus.ENABLED,
                new Role("STUDENT", "学生", SystemType.TEACHING));
        Account teacher = account("teacher1", "t001", "赵老师", AccountStatus.ENABLED,
                new Role("TEACHER", "教师", SystemType.TEACHING));
        accounts.allAccounts = List.of(student, teacher);
        teaching.classes.put("c1", new TeachingClass("c1", "法学2501", "法学2501班", "teacher1", "2026秋", NOW));
        teaching.studentClasses.put("s1", "c1");
        teaching.members.add(new ClassMember("c1", "s1", "S001", NOW, "ACTIVE"));
        teaching.classMemberMap.put("c1", List.of(new ClassMember("c1", "s1", "S001", NOW, "ACTIVE")));
        accounts.classMembers.put("c1", Set.of("s1"));

        AppResult<PageResult<AccountView>> result = service.listAccounts("cred",
                new AccountQuery("c1", "ENABLED", "张", 1, 20));

        assertTrue(result.success());
        assertEquals(1, result.data().records().size());
        AccountView view = result.data().records().get(0);
        assertEquals("s1", view.id());
        assertEquals("s001", view.account());
        assertEquals(IdentityType.STUDENT, view.identity());
        assertEquals(AccountStatus.ENABLED, view.status());
        assertEquals("法学2501班", view.className());
    }

    @Test
    void listApplicationsQueriesTeachingPendingWithDefaults() {
        AccountApplication application = application("a1", SystemType.TEACHING, IdentityType.TEACHER,
                ApplicationStatus.PENDING);
        applications.pendingPage = new PageResult<>(List.of(application), 1, 1, 20);

        AppResult<PageResult<ApplicationView>> result = service.listApplications("cred",
                new ApplicationQuery("PENDING", 0, 0));

        assertTrue(result.success());
        assertEquals(1, result.data().records().size());
        ApplicationView view = result.data().records().get(0);
        assertEquals("a1", view.id());
        assertEquals("a1", view.applicationId());
        assertEquals("zhang", view.account());
        assertEquals("张老师", view.name());
        assertEquals("课程组", view.unit());
        assertEquals(SystemType.TEACHING, view.system());
        assertEquals(IdentityType.TEACHER, view.identity());
        assertEquals(ApplicationStatus.PENDING, view.status());
        assertEquals("申请", view.reason());
        assertFalse(view.submittedAt() == null || view.submittedAt().isBlank());
        assertEquals(view.submittedAt(), view.appliedAt());
        assertEquals(IdentityType.TEACHING_ADMIN, applications.lastApproverIdentity);
        assertEquals(SystemType.TEACHING, applications.lastSystem);
        assertEquals(1, applications.lastPage);
        assertEquals(20, applications.lastSize);
    }

    @Test
    void listApplicationsSupportsAllAndProcessedFilters() {
        AccountApplication approved = application("a2", SystemType.TEACHING, IdentityType.TEACHER,
                ApplicationStatus.APPROVED);
        applications.allPage = new PageResult<>(List.of(approved), 1, 1, 20);
        applications.processedPage = new PageResult<>(List.of(approved), 1, 1, 20);

        AppResult<PageResult<ApplicationView>> all = service.listApplications("cred",
                new ApplicationQuery("全部", 1, 20));
        AppResult<PageResult<ApplicationView>> processed = service.listApplications("cred",
                new ApplicationQuery("已处理", 1, 20));

        assertTrue(all.success());
        assertNull(applications.lastStatus);
        assertEquals(ApplicationStatus.APPROVED, all.data().records().get(0).status());
        assertTrue(processed.success());
        assertEquals(1, processed.data().records().size());
        assertEquals(ApplicationStatus.APPROVED, processed.data().records().get(0).status());
        assertEquals("zhang", processed.data().records().get(0).account());
    }

    @Test
    void listApplicationsMapsApprovedStatusForHistory() {
        AccountApplication approved = application("a3", SystemType.TEACHING, IdentityType.TEACHER,
                ApplicationStatus.APPROVED);
        applications.processedPage = new PageResult<>(List.of(approved), 1, 1, 20);

        AppResult<PageResult<ApplicationView>> result = service.listApplications("cred",
                new ApplicationQuery("PROCESSED", 1, 20));

        assertTrue(result.success());
        assertEquals(1, result.data().records().size());
    }

    @Test
    void classMembersExposeAccountChineseStatusAndFormattedTime() {
        TeachingClass teachingClass = new TeachingClass("c1", "法学2501", "法学2501班", "teacher1", "2026秋", NOW);
        teaching.classes.put("c1", teachingClass);
        accounts.accounts.put("s1", account("s1", "s001", "张三", AccountStatus.ENABLED,
                new Role("STUDENT", "学生", SystemType.TEACHING)));
        teaching.classMemberMap.put("c1", List.of(
                new ClassMember("c1", "s1", "S001", NOW, "ACTIVE")));

        AppResult<ClassMembersView> result = service.classMembers("cred", "c1");

        assertTrue(result.success());
        assertEquals(1, result.data().studentCount());
        ClassMembersView.Member member = result.data().members().get(0);
        assertEquals("s1", member.accountId());
        assertEquals("s001", member.account());
        assertEquals("S001", member.studentNo());
        assertEquals("张三", member.name());
        assertEquals("ACTIVE", member.status());
        assertEquals("在班", member.statusLabel());
        assertEquals("2026-11-28 10:00:00", member.joinedAt());
    }

    @Test
    void listApplicationsViewDoesNotExposePasswordOrApprover() {
        List<String> components = Arrays.stream(ApplicationView.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName)
                .toList();

        assertFalse(components.contains("password"));
        assertFalse(components.contains("approverId"));
        assertFalse(components.contains("approvedAt"));
        assertTrue(components.contains("applicationId"));
        assertTrue(components.contains("submittedAt"));
    }

    @Test
    void listAccountsFiltersTeachingAccountsBeforePaging() {
        Account teacher = account("teacher1", "t001", "赵老师", AccountStatus.ENABLED,
                new Role("TEACHER", "教师", SystemType.TEACHING));
        Account student = account("s1", "s001", "张三", AccountStatus.ENABLED,
                new Role("STUDENT", "学生", SystemType.TEACHING));
        Account annotator = account("a1", "a001", "刘标注", AccountStatus.ENABLED,
                new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION));
        accounts.allAccounts = List.of(teacher, student, annotator);

        AppResult<PageResult<AccountView>> first = service.listAccounts("cred",
                new AccountQuery(null, null, null, 1, 1));
        AppResult<PageResult<AccountView>> second = service.listAccounts("cred",
                new AccountQuery(null, null, null, 2, 1));

        assertTrue(first.success());
        assertEquals(2, first.data().total());
        assertEquals(1, first.data().records().size());
        assertEquals("teacher1", first.data().records().get(0).id());
        assertEquals(2, second.data().total());
        assertEquals(1, second.data().records().size());
        assertEquals("s1", second.data().records().get(0).id());
    }

    @Test
    void reviewApproveCreatesAccountRolesAndNotifies() {
        AccountApplication application = application("a1", SystemType.TEACHING, IdentityType.TEACHER,
                ApplicationStatus.PENDING);
        applications.applications.put("a1", application);
        accounts.generatedId = "new-1";

        AppResult<ProvisionedAccountResult> result = service.reviewApplication("cred",
                new ReviewCommand("a1", "APPROVE", IdentityType.TEACHER, "通过"));

        assertTrue(result.success());
        assertEquals("new-1", accounts.savedAccount.accountId());
        assertEquals("new-1", accounts.savedRolesAccountId);
        assertFalse("123456".equals(accounts.savedAccount.password()));
        assertNotNull(result.data());
        assertEquals(accounts.savedAccount.password(), result.data().temporaryPassword());
        assertEquals(12, result.data().temporaryPassword().length());
        assertTrue(result.data().mustChangePassword());
        assertEquals(1, accounts.savedRoles.size());
        assertEquals("TEACHER", accounts.savedRoles.get(0).code());
        assertEquals(SystemType.TEACHING, accounts.savedRoles.get(0).system());
        assertEquals(ApplicationStatus.APPROVED, applications.lastStatus);
        assertEquals("ta1", applications.lastApproverId);
        assertNotNull(applications.savedApproval);
        assertEquals("APPROVE", applications.savedApproval.action());
        assertEquals(List.of("new-1"), notifications.inAppReceivers);
    }

    @Test
    void reviewRejectsNonTeachingApplication() {
        applications.applications.put("a1",
                application("a1", SystemType.ADMIN, IdentityType.TEACHER, ApplicationStatus.PENDING));

        AppResult<ProvisionedAccountResult> result = service.reviewApplication("cred",
                new ReviewCommand("a1", "APPROVE", IdentityType.TEACHER, "通过"));

        assertFalse(result.success());
        assertEquals("只能审批教学系统账号申请", result.message());
        assertNull(accounts.savedAccount);
        assertNull(applications.lastStatus);
    }

    @Test
    void reviewRejectsIdentityOutsideTeacherAndStudent() {
        applications.applications.put("a1",
                application("a1", SystemType.TEACHING, IdentityType.TEACHER, ApplicationStatus.PENDING));

        AppResult<ProvisionedAccountResult> result = service.reviewApplication("cred",
                new ReviewCommand("a1", "APPROVE", IdentityType.TEACHING_ADMIN, "通过"));

        assertFalse(result.success());
        assertEquals("不能修改申请身份", result.message());
        assertNull(accounts.savedAccount);
    }

    @Test
    void reviewRejectsTeachingAdminApplication() {
        applications.applications.put("a2",
                application("a2", SystemType.TEACHING, IdentityType.TEACHING_ADMIN,
                        ApplicationStatus.PENDING));

        AppResult<ProvisionedAccountResult> result = service.reviewApplication("cred",
                new ReviewCommand("a2", "APPROVE", null, "通过"));

        assertFalse(result.success());
        assertEquals("该申请不属于教学系统教师/学生账号", result.message());
        assertNull(accounts.savedAccount);
    }

    @Test
    void reviewReturnUpdatesStatusWithoutCreatingAccount() {
        applications.applications.put("a1",
                application("a1", SystemType.TEACHING, IdentityType.STUDENT, ApplicationStatus.PENDING));

        AppResult<ProvisionedAccountResult> result = service.reviewApplication("cred",
                new ReviewCommand("a1", "RETURN", null, "补充学号"));

        assertTrue(result.success());
        assertNull(result.data());
        assertEquals(ApplicationStatus.RETURNED, applications.lastStatus);
        assertNull(accounts.savedAccount);
        assertNotNull(applications.savedApproval);
        assertEquals("RETURN", applications.savedApproval.action());
    }

    @Test
    void reviewReturnRequiresReason() {
        applications.applications.put("a1",
                application("a1", SystemType.TEACHING, IdentityType.STUDENT, ApplicationStatus.PENDING));

        AppResult<ProvisionedAccountResult> result = service.reviewApplication("cred",
                new ReviewCommand("a1", "RETURN", null, "  "));

        assertFalse(result.success());
        assertEquals("请填写退回补充原因", result.message());
        assertNull(applications.lastStatus);
    }

    @Test
    void resetStudentPasswordReturnsOneTimeTemporaryPassword() {
        accounts.accounts.put("s1", account("s1", "s001", "张三", AccountStatus.ENABLED,
                new Role("STUDENT", "学生", SystemType.TEACHING)));

        AppResult<ResetPasswordResult> result = service.resetStudentPassword("cred",
                new ResetPasswordCommand("s1"));

        assertTrue(result.success());
        assertEquals("s1", result.data().accountId());
        assertEquals("s001", result.data().account());
        assertNotNull(result.data().temporaryPassword());
        assertFalse(result.data().temporaryPassword().isBlank());
        assertEquals("s1", accounts.savedPasswordAccountId);
        assertEquals(result.data().temporaryPassword(), accounts.savedPassword);
    }

    @Test
    void resetPasswordRejectsNonStudent() {
        accounts.accounts.put("teacher1", account("teacher1", "t001", "赵老师", AccountStatus.ENABLED,
                new Role("TEACHER", "教师", SystemType.TEACHING)));

        AppResult<ResetPasswordResult> result = service.resetStudentPassword("cred",
                new ResetPasswordCommand("teacher1"));

        assertFalse(result.success());
        assertEquals("只能重置学生账号密码", result.message());
        assertNull(accounts.savedPassword);
    }

    @Test
    void resetPasswordRejectsMissingAccount() {
        AppResult<ResetPasswordResult> result = service.resetStudentPassword("cred",
                new ResetPasswordCommand("missing"));

        assertFalse(result.success());
        assertEquals("账号不存在", result.message());
    }

    @Test
    void reviewFailsWhenApplicationMissing() {
        AppResult<ProvisionedAccountResult> result = service.reviewApplication("cred",
                new ReviewCommand("missing", "APPROVE", IdentityType.TEACHER, "通过"));

        assertFalse(result.success());
        assertEquals("申请不存在", result.message());
    }

    private static Account account(String id, String login, String name, AccountStatus status, Role... roles) {
        return new Account(id, login, "pw", name, "课程组", status, List.of(roles));
    }

    private static AccountApplication application(String id, SystemType system, IdentityType identity,
                                                  ApplicationStatus status) {
        return new AccountApplication(id, "zhang", "pw", "张老师", "课程组", system, identity, status,
                NOW.minusDays(1), null, null, "申请");
    }

    private static StoredFile xlsxFile(String fileName, String... rows) {
        List<List<String>> cells = new ArrayList<>();
        cells.add(List.of("班级编号", "班级名称", "学期", "负责教师工号", "学生学号", "学生姓名"));
        for (String row : rows) {
            cells.add(List.of(row.split(",", -1)));
        }
        return new StoredFile("f1", fileName, "xlsx", XlsxSheetWriter.write("名单", cells),
                "ta1", NOW, "CLASS_IMPORT", null);
    }

    private static final class FakeSessionRepository implements SessionRepository {
        private final Map<String, LoginUser> saved = new HashMap<>();

        @Override
        public String save(LoginUser user) {
            saved.put(user.credential(), user);
            return user.credential();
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
        private final Map<String, Account> accounts = new HashMap<>();
        private final Map<String, Account> teachersByNo = new HashMap<>();
        private final Map<String, Set<String>> classMembers = new HashMap<>();
        private List<Account> allAccounts = List.of();
        private Account savedAccount;
        private String savedRolesAccountId;
        private List<Role> savedRoles = List.of();
        private String generatedId = "new-1";
        private String savedPasswordAccountId;
        private String savedPassword;

        @Override
        public Optional<Account> findById(String accountId) {
            return Optional.ofNullable(accounts.get(accountId));
        }

        @Override
        public Optional<Account> findByAccount(String account) {
            return accounts.values().stream().filter(item -> item.account().equals(account)).findFirst();
        }

        @Override
        public PageResult<Account> search(String keyword, int page, int size) {
            return new PageResult<>(allAccounts, allAccounts.size(), page, size);
        }

        @Override
        public PageResult<Account> search(String keyword, IdentityType identity, int page, int size) {
            return new PageResult<>(allAccounts, allAccounts.size(), page, size);
        }

        @Override
        public PageResult<Account> searchTeaching(
                String keyword, AccountStatus status, String classId, int page, int size) {
            List<Account> matched = allAccounts.stream()
                    .filter(item -> item.roles() != null && item.roles().stream()
                            .anyMatch(role -> role.system() == SystemType.TEACHING
                                    && ("TEACHER".equals(role.code()) || "STUDENT".equals(role.code()))))
                    .filter(item -> status == null || item.status() == status)
                    .filter(item -> classId == null || classId.isBlank()
                            || classMembers.getOrDefault(classId, Set.of()).contains(item.accountId()))
                    .toList();
            int from = Math.min(Math.max(page - 1, 0) * size, matched.size());
            return new PageResult<>(matched.subList(from, Math.min(from + size, matched.size())),
                    matched.size(), Math.max(page, 1), size);
        }

        @Override
        public String save(Account account) {
            savedAccount = new Account(generatedId, account.account(), account.password(), account.name(),
                    account.unit(), account.status(), account.roles());
            accounts.put(generatedId, savedAccount);
            return generatedId;
        }

        @Override
        public void updateStatus(String accountId, AccountStatus status, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Role> findRoles(String accountId) {
            return accounts.containsKey(accountId) ? accounts.get(accountId).roles() : List.of();
        }

        @Override
        public void saveRoles(String accountId, List<Role> roles, String operatorId, LocalDateTime time) {
            savedRolesAccountId = accountId;
            savedRoles = roles;
        }

        @Override
        public void saveChangeLog(AccountChangeLog log) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updatePassword(String accountId, String password, String operatorId,
                                   LocalDateTime time) {
            savedPasswordAccountId = accountId;
            savedPassword = password;
        }
    }

    private static final class FakeApplicationRepository implements ApplicationRepository {
        private final Map<String, AccountApplication> applications = new LinkedHashMap<>();
        private PageResult<AccountApplication> pendingPage = new PageResult<>(List.of(), 0, 1, 20);
        private PageResult<AccountApplication> allPage = new PageResult<>(List.of(), 0, 1, 20);
        private IdentityType lastApproverIdentity;
        private SystemType lastSystem;
        private int lastPage;
        private int lastSize;
        private ApplicationStatus lastStatus;
        private String lastApproverId;
        private ApprovalRecord savedApproval;
        private PageResult<AccountApplication> processedPage = new PageResult<>(List.of(), 0, 1, 20);

        @Override
        public String save(AccountApplication application) {
            applications.put(application.applicationId(), application);
            return application.applicationId();
        }

        @Override
        public Optional<AccountApplication> findById(String applicationId) {
            return Optional.ofNullable(applications.get(applicationId));
        }

        @Override
        public PageResult<AccountApplication> findPending(IdentityType approverIdentity, SystemType system,
                                                          int page, int size) {
            lastApproverIdentity = approverIdentity;
            lastSystem = system;
            lastPage = page;
            lastSize = size;
            return pendingPage;
        }

        @Override
        public PageResult<AccountApplication> findApplications(IdentityType approverIdentity, SystemType system,
                                                               ApplicationStatus status, int page, int size) {
            lastApproverIdentity = approverIdentity;
            lastSystem = system;
            lastStatus = status;
            lastPage = page;
            lastSize = size;
            if (status == null) {
                return allPage;
            }
            return status == ApplicationStatus.PENDING ? pendingPage : processedPage;
        }

        @Override
        public PageResult<AccountApplication> findProcessed(IdentityType approverIdentity, SystemType system,
                                                            int page, int size) {
            lastApproverIdentity = approverIdentity;
            lastSystem = system;
            lastStatus = null;
            lastPage = page;
            lastSize = size;
            return processedPage;
        }

        @Override
        public Optional<AccountApplication> findPendingByAccount(String account) {
            return applications.values().stream()
                    .filter(item -> item.status() == ApplicationStatus.PENDING)
                    .filter(item -> account != null && account.equals(item.account()))
                    .findFirst();
        }

        @Override
        public Optional<AccountApplication> findLatestByAccount(String account) {
            return applications.values().stream()
                    .filter(item -> account != null && account.equals(item.account()))
                    .findFirst();
        }

        @Override
        public void updateStatus(String applicationId, ApplicationStatus status, String approverId,
                                 LocalDateTime time, String note) {
            lastStatus = status;
            lastApproverId = approverId;
        }

        @Override
        public void saveApproval(ApprovalRecord record) {
            savedApproval = record;
        }

        @Override
        public java.util.List<ApprovalRecord> findApprovals(String applicationId) {
            return java.util.List.of();
        }
    }

    private static final class FakeTeachingAdminRepository implements TeachingAdminRepository {
        private final Map<String, TeachingClass> classes = new LinkedHashMap<>();
        private final List<TeachingClass> savedClasses = new ArrayList<>();
        private final List<ClassMember> members = new ArrayList<>();
        private final Map<String, List<ClassMember>> classMemberMap = new HashMap<>();
        private final List<String> createdStudents = new ArrayList<>();
        private final Map<String, ImportRecord> importRecords = new LinkedHashMap<>();
        private final Map<String, String> studentClasses = new HashMap<>();
        private PageResult<TeachingClass> classPage = new PageResult<>(List.of(), 0, 1, 20);
        private String lastClassTerm;
        private String lastClassTeacher;

        @Override
        public String saveClass(TeachingClass teachingClass) {
            String classId = teachingClass.classId() == null
                    ? "class-" + (savedClasses.size() + 1) : teachingClass.classId();
            TeachingClass stored = new TeachingClass(classId, teachingClass.classCode(), teachingClass.name(),
                    teachingClass.teacherId(), teachingClass.term(), teachingClass.createdAt());
            savedClasses.removeIf(item -> item.classId().equals(classId));
            savedClasses.add(stored);
            classes.put(classId, stored);
            return classId;
        }

        @Override
        public Optional<TeachingClass> findClass(String classId) {
            return Optional.ofNullable(classes.get(classId));
        }

        @Override
        public Optional<TeachingClass> findClassByCode(String classCode) {
            return classes.values().stream()
                    .filter(item -> item.classCode().equals(classCode))
                    .findFirst();
        }

        @Override
        public PageResult<TeachingClass> findClasses(String term, String teacherId, int page, int size) {
            lastClassTerm = term;
            lastClassTeacher = teacherId;
            return classPage;
        }

        @Override
        public void saveClassMember(String classId, String studentId, String studentNo, LocalDateTime joinedAt,
                                    String status) {
            members.add(new ClassMember(classId, studentId, studentNo, joinedAt, status));
            classMemberMap.computeIfAbsent(classId, key -> new ArrayList<>())
                    .add(new ClassMember(classId, studentId, studentNo, joinedAt, status));
            studentClasses.put(studentId, classId);
        }

        @Override
        public List<ClassMember> findClassMembers(String classId) {
            return classMemberMap.getOrDefault(classId, List.of());
        }

        @Override
        public void transferClass(String studentId, String fromClassId, String toClassId, LocalDateTime time) {
            studentClasses.put(studentId, toClassId);
            classMemberMap.computeIfAbsent(toClassId, key -> new ArrayList<>())
                    .add(new ClassMember(toClassId, studentId, null, time, "ACTIVE"));
        }

        @Override
        public String saveImportRecord(ImportRecord record) {
            String importId = record.importId() == null ? "imp-" + (importRecords.size() + 1) : record.importId();
            importRecords.put(importId, new ImportRecord(importId, record.operatorId(), record.importedAt(),
                    record.classCount(), record.studentCount(), record.failures(),
                    record.fileId(), record.resultFileId()));
            return importId;
        }

        @Override
        public Optional<ImportRecord> findImportRecord(String importId) {
            return Optional.ofNullable(importRecords.get(importId));
        }

        @Override
        public Optional<TeachingClass> findClassByStudentId(String studentId) {
            String classId = studentClasses.get(studentId);
            return classId == null ? Optional.empty() : Optional.ofNullable(classes.get(classId));
        }

        @Override
        public Optional<Account> findByStudentNo(String studentNo) {
            return createdStudents.contains(studentNo)
                    ? Optional.of(new Account("stu-" + studentNo, studentNo, "pw", "student", null,
                    AccountStatus.ENABLED, List.of()))
                    : Optional.empty();
        }

        @Override
        public Optional<Account> findByTeacherNo(String teacherNo) {
            return Optional.empty();
        }

        @Override
        public StudentAccountResult createStudentAccount(String studentNo, String name, String classId) {
            createdStudents.add(studentNo);
            studentClasses.put("stu-" + studentNo, classId);
            return new StudentAccountResult("stu-" + studentNo, "init", null, true);
        }
    }

    private static final class FakeFileRepository implements FileRepository {
        private final Map<String, StoredFile> files = new HashMap<>();

        @Override
        public String save(String fileName, String format, byte[] content, String uploaderId,
                           LocalDateTime time, String type) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<StoredFile> find(String fileId) {
            return Optional.ofNullable(files.get(fileId));
        }

        @Override
        public void delete(String fileId) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeIdentityRule implements IdentityRule {
        private boolean enabled = true;
        private DataScope scope = DataScope.TEACHING_ACCOUNTS;
        private final Set<IdentityType> roles = Set.of(IdentityType.TEACHING_ADMIN);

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
            return enabled;
        }

        @Override
        public List<IdentityOption> availableIdentities(Account account) {
            return List.of();
        }
    }

    private static final class FakeAccountRule implements AccountRule {
        private final Map<ApprovalAction, ApplicationStatus> next = Map.of(
                ApprovalAction.APPROVE, ApplicationStatus.APPROVED,
                ApprovalAction.RETURN, ApplicationStatus.RETURNED,
                ApprovalAction.REJECT, ApplicationStatus.REJECTED);

        @Override
        public ApplicationStatus nextApplicationStatus(ApplicationStatus current, ApprovalAction action) {
            return next.get(action);
        }

        @Override
        public String checkRoleCombination(List<com.seii.legal.common.enums.IdentityType> roles) {
            return null;
        }

        @Override
        public boolean atLeastOneRole(List<Role> roles, Role removed) {
            return true;
        }

        @Override
        public boolean canModifyOtherRole(String operatorId, String targetAccountId) {
            return true;
        }
    }

    private static final class FakeTeachingAdminRule implements TeachingAdminRule {
        private final Map<String, String> teacherIds = new HashMap<>();
        private boolean rejectBlankStudentNo;

        @Override
        public String classAction(String classCode, List<TeachingClass> existing) {
            return existing.isEmpty() ? "CREATE" : "UPDATE";
        }

        @Override
        public boolean uniqueStudentNo(String studentNo, List<Account> existing) {
            return existing.stream().noneMatch(item -> item.account().equals(studentNo));
        }

        @Override
        public String studentClass(String studentId, String classId, List<ClassMember> members) {
            return members.stream().anyMatch(item -> item.studentId().equals(studentId)) ? "STAY" : "JOIN";
        }

        @Override
        public Optional<String> matchTeacher(String teacherNo, List<Account> teachers) {
            return Optional.ofNullable(teacherIds.get(teacherNo));
        }

        @Override
        public ImportRow checkRow(ImportRow row) {
            if (rejectBlankStudentNo && (row.studentNo() == null || row.studentNo().isBlank())) {
                return new ImportRow(row.rowNo(), row.classNo(), row.studentNo(), row.name(), row.teacherNo(),
                        List.of("缺少学号"));
            }
            return row;
        }

        @Override
        public Account studentAccount(String studentNo, String name) {
            return new Account(null, studentNo, "pw", name, null, AccountStatus.ENABLED, List.of());
        }
    }

    private static final class FakeNotificationService implements NotificationService {
        private final List<String> inAppReceivers = new ArrayList<>();

        @Override
        public String sendInApp(String receiverId, String content, String type) {
            inAppReceivers.add(receiverId);
            return "n-" + inAppReceivers.size();
        }

        @Override
        public boolean sendMail(String receiver, String subject, String content) {
            return true;
        }
    }
}
