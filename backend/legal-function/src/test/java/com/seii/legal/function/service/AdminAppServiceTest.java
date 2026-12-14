package com.seii.legal.function.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.GuideCatalog;
import com.seii.legal.data.entity.GuideDiagramRules;
import com.seii.legal.data.entity.GuideRelationItem;
import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskProgress;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.ApplicationRepository;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.function.dto.AdminDtos;
import com.seii.legal.function.dto.teachingadmin.ProvisionedAccountResult;
import com.seii.legal.function.event.DomainNotificationEvent;
import com.seii.legal.function.event.NotificationEventListener;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.GuideVersionRegistry;
import com.seii.legal.rule.guide.GuideRule;
import com.seii.legal.rule.identity.AccountRule;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.notification.NotificationService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class AdminAppServiceTest {

    private SessionRepository sessionRepository;
    private AccountRepository accountRepository;
    private ApplicationRepository applicationRepository;
    private GuideRepository guideRepository;
    private FileRepository fileRepository;
    private TaskRepository taskRepository;
    private AnnotationRepository annotationRepository;
    private TeachingAdminRepository teachingAdminRepository;
    private IdentityRule identityRule;
    private AccountRule accountRule;
    private GuideRule guideRule;
    private ApplicationEventPublisher eventPublisher;
    private AdminAppService service;

    @BeforeEach
    void setUp() {
        sessionRepository = mock(SessionRepository.class);
        accountRepository = mock(AccountRepository.class);
        applicationRepository = mock(ApplicationRepository.class);
        guideRepository = mock(GuideRepository.class);
        fileRepository = mock(FileRepository.class);
        taskRepository = mock(TaskRepository.class);
        annotationRepository = mock(AnnotationRepository.class);
        teachingAdminRepository = mock(TeachingAdminRepository.class);
        identityRule = mock(IdentityRule.class);
        accountRule = mock(AccountRule.class);
        guideRule = mock(GuideRule.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        AuthActionTemplate authTemplate = new AuthActionTemplate(sessionRepository, accountRepository, identityRule);
        service = new AdminAppService(
                authTemplate, applicationRepository, accountRepository, guideRepository,
                new GuideVersionRegistry(guideRepository),
                fileRepository, taskRepository, annotationRepository, teachingAdminRepository,
                accountRule, guideRule, eventPublisher);
    }

    @Test
    void reviewApplicationApproveCreatesAccountAndPublishesNotification() {
        stubAdminSession();
        AccountApplication app = new AccountApplication(
                "app-1", "20260001", null, "张三", "法学院",
                SystemType.ANNOTATION, IdentityType.ANNOTATOR, ApplicationStatus.PENDING,
                LocalDateTime.now(), null, null, "申请标注");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(accountRule.nextApplicationStatus(ApplicationStatus.PENDING, AccountRule.ApprovalAction.APPROVE))
                .thenReturn(ApplicationStatus.APPROVED);
        when(accountRepository.save(any(Account.class))).thenReturn("acc-new");

        AppResult<ProvisionedAccountResult> res = service.reviewApplication(
                "cred-admin",
                new AdminDtos.ReviewApplicationRequest("app-1", AccountRule.ApprovalAction.APPROVE, null, "同意"));

        assertTrue(res.success());
        ArgumentCaptor<Account> accountCaptor = ArgumentCaptor.forClass(Account.class);
        verify(accountRepository).save(accountCaptor.capture());
        String temporaryPassword = accountCaptor.getValue().password();
        // 不得再写死 123456，临时密码只在审批响应中返回一次。
        assertFalse("123456".equals(temporaryPassword));
        assertEquals(12, temporaryPassword.length());
        assertEquals("20260001", res.data().account());
        assertEquals(temporaryPassword, res.data().temporaryPassword());
        assertTrue(res.data().mustChangePassword());
        verify(accountRepository).saveRoles(eq("acc-new"), any(), eq("u1"), any());
        ArgumentCaptor<DomainNotificationEvent> captor = ArgumentCaptor.forClass(DomainNotificationEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertEquals(List.of("acc-new"), captor.getValue().receiverIds());
        assertTrue(captor.getValue().content().contains("已批准"));
        assertFalse(captor.getValue().content().contains("APPROVED"));
        assertFalse(captor.getValue().content().contains(temporaryPassword));
        assertTrue(captor.getValue().sendMail());
    }

    @Test
    void reviewApplicationRejectsAlreadyReviewedApplication() {
        stubAdminSession();
        AccountApplication app = new AccountApplication(
                "app-1", "20260001", null, "张三", "法学院",
                SystemType.TEACHING, IdentityType.STUDENT, ApplicationStatus.APPROVED,
                LocalDateTime.now(), null, null, "已处理");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));

        AppResult<ProvisionedAccountResult> res = service.reviewApplication(
                "cred-admin",
                new AdminDtos.ReviewApplicationRequest("app-1", AccountRule.ApprovalAction.APPROVE, null, null));

        assertFalse(res.success());
        assertEquals("这条申请已经审批", res.message());
        verify(accountRepository, never()).save(any(Account.class));
    }

    @Test
    void reviewApplicationRejectsCrossRoleCombination() {
        stubAdminSession();
        AccountApplication app = new AccountApplication(
                "app-1", "20260001", null, "张三", "法学院",
                SystemType.TEACHING, IdentityType.STUDENT, ApplicationStatus.PENDING,
                LocalDateTime.now(), null, null, "申请学习");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(accountRule.nextApplicationStatus(ApplicationStatus.PENDING, AccountRule.ApprovalAction.APPROVE))
                .thenReturn(ApplicationStatus.APPROVED);
        when(accountRule.checkRoleCombination(List.of(IdentityType.ADMIN, IdentityType.STUDENT)))
                .thenReturn("管理员不能与学生、教师、标注员等业务身份同时授予");

        AppResult<ProvisionedAccountResult> res = service.reviewApplication(
                "cred-admin",
                new AdminDtos.ReviewApplicationRequest("app-1", AccountRule.ApprovalAction.APPROVE,
                        List.of(IdentityType.ADMIN, IdentityType.STUDENT), "同意"));

        assertFalse(res.success());
        assertEquals("管理员不能与学生、教师、标注员等业务身份同时授予", res.message());
        verify(accountRepository, never()).save(any(Account.class));
    }

    @Test
    void reviewApplicationRejectsExistingLogin() {
        stubAdminSession();
        AccountApplication app = new AccountApplication(
                "app-1", "20260001", null, "张三", "法学院",
                SystemType.ANNOTATION, IdentityType.ANNOTATOR, ApplicationStatus.PENDING,
                LocalDateTime.now(), null, null, "申请标注");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(accountRule.nextApplicationStatus(ApplicationStatus.PENDING, AccountRule.ApprovalAction.APPROVE))
                .thenReturn(ApplicationStatus.APPROVED);
        when(accountRepository.findByAccount("20260001")).thenReturn(Optional.of(new Account(
                "u9", "20260001", "123456", "张三", "法学院", AccountStatus.ENABLED,
                List.of(new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION)))));

        AppResult<ProvisionedAccountResult> res = service.reviewApplication(
                "cred-admin",
                new AdminDtos.ReviewApplicationRequest("app-1", AccountRule.ApprovalAction.APPROVE, null, "同意"));

        assertFalse(res.success());
        assertEquals("账号已经存在，无法批准该申请", res.message());
        verify(applicationRepository, never()).updateStatus(any(), any(), any(), any(), any());
    }

    @Test
    void updateAccountRolesRejectsCrossRoleCombination() {
        stubAdminSession();
        when(accountRule.canModifyOtherRole("u1", "u2")).thenReturn(true);
        when(accountRule.checkRoleCombination(List.of(IdentityType.ADMIN, IdentityType.STUDENT)))
                .thenReturn("管理员不能与学生、教师、标注员等业务身份同时授予");

        AppResult<Void> res = service.updateAccountRoles(
                "cred-admin",
                new AdminDtos.UpdateAccountRolesRequest("u2",
                        List.of(IdentityType.ADMIN, IdentityType.STUDENT), AccountStatus.ENABLED, "调整"));

        assertFalse(res.success());
        assertEquals("管理员不能与学生、教师、标注员等业务身份同时授予", res.message());
        verify(accountRepository, never()).saveRoles(any(), any(), any(), any());
    }

    @Test
    void updateAccountRolesRejectsSelfModification() {
        stubAdminSession();
        when(accountRule.canModifyOtherRole("u1", "u1")).thenReturn(false);

        AppResult<Void> res = service.updateAccountRoles(
                "cred-admin",
                new AdminDtos.UpdateAccountRolesRequest("u1", List.of(IdentityType.ADMIN), AccountStatus.ENABLED, "自改"));

        assertFalse(res.success());
        assertEquals("自己的角色由其他管理员修改", res.message());
    }

    @Test
    void reviewApplicationReturnRequiresReason() {
        stubAdminSession();
        AccountApplication app = new AccountApplication(
                "app-1", "20260001", null, "张三", "法学院",
                SystemType.TEACHING, IdentityType.STUDENT, ApplicationStatus.PENDING,
                LocalDateTime.now(), null, null, "申请");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(accountRule.nextApplicationStatus(ApplicationStatus.PENDING, AccountRule.ApprovalAction.RETURN))
                .thenReturn(ApplicationStatus.RETURNED);

        AppResult<ProvisionedAccountResult> res = service.reviewApplication("cred-admin",
                new AdminDtos.ReviewApplicationRequest("app-1", AccountRule.ApprovalAction.RETURN,
                        null, "  "));

        assertFalse(res.success());
        assertEquals("请填写退回补充原因", res.message());
        verify(applicationRepository, never()).updateStatus(any(), any(), any(), any(), any());
    }

    @Test
    void updateAccountRolesRemovesClassMembershipWhenStudentRoleRemoved() {
        stubAdminSession();
        when(accountRule.canModifyOtherRole("u1", "u2")).thenReturn(true);
        when(accountRule.atLeastOneRole(any(), isNull())).thenReturn(true);
        Account target = new Account("u2", "20260001", "pw", "张三", "法学院", AccountStatus.ENABLED,
                List.of(new Role("STUDENT", "学生", SystemType.TEACHING)));
        when(accountRepository.findById("u2")).thenReturn(Optional.of(target));

        AppResult<Void> res = service.updateAccountRoles("cred-admin",
                new AdminDtos.UpdateAccountRolesRequest("u2",
                        List.of(IdentityType.TEACHER), AccountStatus.ENABLED, "调整"));

        assertTrue(res.success());
        verify(teachingAdminRepository).removeClassMember(eq("u2"), any());
    }

    @Test
    void overviewReportsAdjudicatedAndPendingConflicts() {
        stubAdminSession();
        AnnotationTask task = new AnnotationTask("t1", SystemType.ANNOTATION, "任务", "",
                LocalDateTime.now().plusDays(1), "g", List.of("d1"), List.of("a1", "a2"), "arb",
                TaskStatus.CUTTING_PENDING, true, "u1", LocalDateTime.now(), null);
        when(taskRepository.findAll(eq(SystemType.ANNOTATION), anyInt(), anyInt()))
                .thenReturn(new PageResult<>(List.of(task), 1, 1, 1000));
        when(taskRepository.findProgress("t1")).thenReturn(new TaskProgress(2, 2, 0, 0, 0, 0.0));
        TaskRound round = new TaskRound("r1", "t1", "d1", RoundType.CUTTING, 1, "OPEN",
                LocalDateTime.now(), null);
        when(taskRepository.findCurrentRound("t1", "d1", RoundType.CUTTING))
                .thenReturn(Optional.of(round));
        when(annotationRepository.findSubmissionsByRound(eq("r1"), isNull()))
                .thenReturn(List.of(
                        new Submission("s1", "t1", "d1", RoundType.CUTTING, "r1", "a1",
                                LocalDateTime.now(), "g", "A", SubmissionStatus.SUBMITTED, null),
                        new Submission("s2", "t1", "d1", RoundType.CUTTING, "r1", "a2",
                                LocalDateTime.now(), "g", "B", SubmissionStatus.SUBMITTED, null)));

        AppResult<AdminDtos.OverviewResponse> res = service.overview(
                "cred-admin", SystemType.ANNOTATION, 1, 20);

        assertTrue(res.success());
        assertEquals(0L, res.data().totalConflicts());
        assertEquals(1L, res.data().pendingConflictCount());
        assertEquals(1, res.data().tasks().get(0).pendingConflicts());
    }

    @Test
    void notificationListenerSwallowsMailFailureAndKeepsInApp() {
        NotificationService notificationService = mock(NotificationService.class);
        when(notificationService.sendMail(any(), any(), any())).thenThrow(new RuntimeException("SMTP down"));
        NotificationEventListener listener = new NotificationEventListener(notificationService);

        listener.onDomainNotification(new DomainNotificationEvent(
                List.of("u2"), "APPROVAL_RESULT", "审批结果", "已通过", true));

        verify(notificationService).sendInApp("u2", "已通过", "APPROVAL_RESULT");
        verify(notificationService).sendMail("u2", "审批结果", "已通过");
    }

    @Test
    void guideDetailRejectsMissingVersion() {
        stubAdminSession();
        when(guideRepository.findVersion("v1.1")).thenReturn(Optional.empty());

        AppResult<AdminDtos.GuideDetailResponse> result = service.guideDetail("cred-admin", "v1.1");

        assertFalse(result.success());
        assertEquals("指南版本不存在", result.message());
    }

    @Test
    void parseGuideReportsZeroLabelsAsErrorsAndDisallowsSave() {
        stubAdminSession();
        StoredFile file = new StoredFile("f-empty", "空指南.docx", "docx", new byte[]{1}, "u1",
                LocalDateTime.now(), "GUIDE", null);
        when(fileRepository.find("f-empty")).thenReturn(Optional.of(file));
        when(guideRule.parseLabels(file.content(), file.format())).thenReturn(
                new GuideRule.GuideParseResult(emptyContent(), 0,
                        List.of(), List.of("未从指南文件中解析到任何标签")));

        AppResult<AdminDtos.GuideParseResponse> result = service.parseGuide(
                "cred-admin", new AdminDtos.GuideParseRequest("f-empty"));

        assertTrue(result.success());
        assertEquals(0, result.data().parsedCount());
        assertEquals(List.of("未从指南文件中解析到任何标签"), result.data().errors());
        assertFalse(result.data().canSave());
        assertTrue(result.data().nonProps().isEmpty());
        assertFalse(result.data().content().diagramRules().legend().size() > 0);
    }

    @Test
    void parseGuideReturnsWarningsAndParsedCount() {
        stubAdminSession();
        StoredFile file = new StoredFile("f-ok", "指南.docx", "docx", new byte[]{1}, "u1",
                LocalDateTime.now(), "GUIDE", null);
        when(fileRepository.find("f-ok")).thenReturn(Optional.of(file));
        when(guideRule.parseLabels(file.content(), file.format())).thenReturn(
                new GuideRule.GuideParseResult(fullContent(), 16,
                        List.of("未解析到图示规则说明，可在保存前手工补充"), List.of()));

        AppResult<AdminDtos.GuideParseResponse> result = service.parseGuide(
                "cred-admin", new AdminDtos.GuideParseRequest("f-ok"));

        assertTrue(result.success());
        assertEquals(16, result.data().parsedCount());
        assertEquals(1, result.data().warnings().size());
        assertTrue(result.data().errors().isEmpty());
        assertTrue(result.data().canSave());
        assertEquals(1, result.data().nonProps().size());
        assertEquals(1, result.data().relations().size());
    }

    @Test
    void importGuideRejectsZeroLabelParseAndDoesNotSave() {
        stubAdminSession();
        StoredFile file = new StoredFile("f-empty", "空指南.docx", "docx", new byte[]{1}, "u1",
                LocalDateTime.now(), "GUIDE", null);
        when(fileRepository.find("f-empty")).thenReturn(Optional.of(file));
        when(guideRule.parseLabels(file.content(), file.format())).thenReturn(
                new GuideRule.GuideParseResult(emptyContent(), 0,
                        List.of(), List.of("未从指南文件中解析到任何标签")));
        when(guideRepository.findAll()).thenReturn(List.of());
        when(guideRule.canSaveVersion(eq("v1.4"), any())).thenReturn(true);

        AppResult<AdminDtos.ImportGuideResponse> result = service.importGuide("cred-admin",
                new AdminDtos.ImportGuideRequest("v1.4", "全部任务", "f-empty", null));

        assertFalse(result.success());
        assertTrue(result.message().contains("未从指南文件中解析到任何标签"));
        verify(guideRepository, never()).saveVersion(any(GuideVersion.class));
    }

    @Test
    void importGuideRejectsContentWithDuplicateCodesWithoutDefaultFallback() {
        stubAdminSession();
        when(guideRepository.findAll()).thenReturn(List.of());
        when(guideRule.canSaveVersion(eq("v1.4"), any())).thenReturn(true);
        GuideDiagramRules emptyRules = new GuideDiagramRules(java.util.Map.of(), java.util.Map.of(), List.of());
        AdminDtos.GuideContentPayload payload = new AdminDtos.GuideContentPayload(
                List.of(new GuideTypeItem("IS", "争议焦点", "非命题")),
                List.of(new GuideTypeItem("SF", "个别事实判断", "事实")),
                List.of(new GuideRelationItem("S", "支持关系"), new GuideRelationItem("S", "重复关系")),
                emptyRules);

        AppResult<AdminDtos.ImportGuideResponse> result = service.importGuide("cred-admin",
                new AdminDtos.ImportGuideRequest("v1.4", "全部任务", null, payload));

        assertFalse(result.success());
        assertTrue(result.message().contains("指南标签代码不能重复"));
        verify(guideRepository, never()).saveVersion(any(GuideVersion.class));
    }

    @Test
    void importGuideRejectsMissingRelationTypesInsteadOfUsingDefaults() {
        stubAdminSession();
        when(guideRepository.findAll()).thenReturn(List.of());
        when(guideRule.canSaveVersion(eq("v1.4"), any())).thenReturn(true);
        AdminDtos.GuideContentPayload payload = new AdminDtos.GuideContentPayload(
                List.of(new GuideTypeItem("IS", "争议焦点", "非命题")),
                List.of(new GuideTypeItem("SF", "个别事实判断", "事实")),
                List.of(),
                new GuideDiagramRules(java.util.Map.of(), java.util.Map.of(), List.of()));

        AppResult<AdminDtos.ImportGuideResponse> result = service.importGuide("cred-admin",
                new AdminDtos.ImportGuideRequest("v1.4", "全部任务", null, payload));

        assertFalse(result.success());
        assertTrue(result.message().contains("指南缺少关系类型"));
        verify(guideRepository, never()).saveVersion(any(GuideVersion.class));
    }

    @Test
    void listGuidesMarksCurrentVersionAmongActiveAndArchived() {
        stubAdminSession();
        GuideVersion old = guide("v1.2", "ACTIVE", LocalDateTime.of(2026, 11, 20, 9, 0));
        GuideVersion current = guide("v1.3", "ACTIVE", LocalDateTime.of(2026, 12, 1, 9, 0));
        GuideVersion archived = guide("v1.1", "ARCHIVED", LocalDateTime.of(2026, 10, 1, 9, 0));
        when(guideRepository.findAvailable()).thenReturn(List.of(current, old));
        when(guideRepository.findAll()).thenReturn(List.of(current, old, archived));

        AppResult<AdminDtos.GuideListResponse> result = service.listGuides("cred-admin");

        assertTrue(result.success());
        assertEquals("v1.3", result.data().currentVersion());
        assertEquals("v1.3", result.data().latest());
        assertEquals(3, result.data().versions().size());
        assertTrue(result.data().versions().get(0).current());
        assertEquals("v1.3", result.data().versions().get(0).version());
        AdminDtos.GuideVersionItem archivedItem = result.data().versions().stream()
                .filter(item -> "v1.1".equals(item.version())).findFirst().orElseThrow();
        assertFalse(archivedItem.current());
        assertEquals("ARCHIVED", archivedItem.status());
    }

    @Test
    void setCurrentGuideDemotesOtherActiveAndPromotesTarget() {
        stubAdminSession();
        GuideVersion old = guide("v1.2", "ACTIVE", LocalDateTime.of(2026, 11, 20, 9, 0));
        GuideVersion current = guide("v1.3", "ACTIVE", LocalDateTime.of(2026, 12, 1, 9, 0));
        when(guideRepository.findVersion("v1.2")).thenReturn(Optional.of(old));
        when(guideRepository.findAvailable()).thenReturn(List.of(current, old));

        AppResult<Void> result = service.setCurrentGuide("cred-admin", "v1.2");

        assertTrue(result.success());
        verify(guideRepository).updateStatuses("ACTIVE", "AVAILABLE");
        verify(guideRepository).updateStatus("v1.2", "ACTIVE");
    }

    @Test
    void archiveCurrentGuideIsRejected() {
        stubAdminSession();
        GuideVersion current = guide("v1.3", "ACTIVE", LocalDateTime.of(2026, 12, 1, 9, 0));
        when(guideRepository.findVersion("v1.3")).thenReturn(Optional.of(current));
        when(guideRepository.findAvailable()).thenReturn(List.of(current));

        AppResult<Void> result = service.archiveGuide("cred-admin", "v1.3");

        assertFalse(result.success());
        assertTrue(result.message().contains("当前生效版本"));
        verify(guideRepository, never()).updateStatus("v1.3", "ARCHIVED");
    }

    @Test
    void restoreArchivedGuideAsAvailable() {
        stubAdminSession();
        GuideVersion archived = guide("v1.1", "ARCHIVED", LocalDateTime.of(2026, 10, 1, 9, 0));
        when(guideRepository.findVersion("v1.1")).thenReturn(Optional.of(archived));

        AppResult<Void> result = service.restoreGuide("cred-admin", "v1.1");

        assertTrue(result.success());
        verify(guideRepository).updateStatus("v1.1", "AVAILABLE");
    }

    private static GuideVersion guide(String version, String status, LocalDateTime importedAt) {
        return new GuideVersion(version, "全部任务", importedAt, "u1", status,
                List.of(new GuideTypeItem("IS", "争议焦点", "非命题")),
                List.of(new GuideTypeItem("SF", "个别事实判断", "事实")),
                List.of(new GuideRelationItem("S", "支持关系")),
                GuideCatalog.diagramRules(), null);
    }

    private static GuideRule.GuideContent emptyContent() {
        return new GuideRule.GuideContent(List.of(), List.of(), List.of(),
                new GuideDiagramRules(java.util.Map.of(), java.util.Map.of(), List.of()));
    }

    private static GuideRule.GuideContent fullContent() {
        return new GuideRule.GuideContent(
                List.of(new GuideTypeItem("IS", "争议焦点", "非命题")),
                List.of(new GuideTypeItem("SF", "个别事实判断", "事实")),
                List.of(new GuideRelationItem("S", "支持关系")),
                GuideCatalog.diagramRules());
    }

    private void stubAdminSession() {
        LoginUser admin = new LoginUser("u1", SystemType.ADMIN, IdentityType.ADMIN, "cred-admin", LocalDateTime.now().plusHours(2));
        Account adminAcc = new Account("u1", "admin", "123456", "管理员", "系统管理组", AccountStatus.ENABLED,
                List.of(new Role("ADMIN", "系统管理员", SystemType.ADMIN)));
        when(sessionRepository.findByCredential("cred-admin")).thenReturn(Optional.of(admin));
        when(accountRepository.findById("u1")).thenReturn(Optional.of(adminAcc));
        when(identityRule.isEnabled(adminAcc)).thenReturn(true);
        when(identityRule.hasRole(adminAcc, IdentityType.ADMIN)).thenReturn(true);
        when(identityRule.resolveScope(admin, null, null)).thenReturn(DataScope.ALL_TASKS);
    }
}
