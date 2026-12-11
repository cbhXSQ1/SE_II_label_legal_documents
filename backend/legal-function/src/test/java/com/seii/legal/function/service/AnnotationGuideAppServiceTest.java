package com.seii.legal.function.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.GuideCatalog;
import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.ReadingRecord;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.annotation.ConfirmGuideCommand;
import com.seii.legal.function.dto.annotation.TaskGuideView;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.GuideVersionRegistry;
import com.seii.legal.rule.identity.IdentityRule;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 指南版本生命周期：旧任务按自身版本解析，版本缺失时给出明确错误而不是伪造内容。 */
class AnnotationGuideAppServiceTest {

    private static final String CRED = "cred-annotator";

    private SessionRepository sessions;
    private AccountRepository accounts;
    private GuideRepository guides;
    private TaskRepository tasks;
    private AnnotationGuideAppService service;

    @BeforeEach
    void setUp() {
        sessions = mock(SessionRepository.class);
        accounts = mock(AccountRepository.class);
        guides = mock(GuideRepository.class);
        tasks = mock(TaskRepository.class);
        IdentityRule identities = mock(IdentityRule.class);

        LoginUser user = new LoginUser("u1", SystemType.ANNOTATION, IdentityType.ANNOTATOR,
                CRED, LocalDateTime.now().plusHours(2));
        Account account = new Account("u1", "annotator", "pw", "标注员", "课程组",
                AccountStatus.ENABLED,
                List.of(new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION)));
        when(sessions.findByCredential(CRED)).thenReturn(Optional.of(user));
        when(accounts.findById("u1")).thenReturn(Optional.of(account));
        when(identities.isEnabled(account)).thenReturn(true);
        when(identities.hasRole(account, IdentityType.ANNOTATOR)).thenReturn(true);
        when(identities.resolveScope(user, "t3", null)).thenReturn(DataScope.OWN_TASKS);

        AuthActionTemplate template = new AuthActionTemplate(sessions, accounts, identities);
        service = new AnnotationGuideAppService(template, tasks,
                guides, new GuideVersionRegistry(guides));
    }

    @Test
    void taskGuideReadsVersionBoundToOldTaskEvenWhenArchived() {
        when(tasks.findById("t3")).thenReturn(Optional.of(task("v1.2")));
        when(guides.findReference("TASK", "t3")).thenReturn(Optional.empty());
        when(guides.findVersion("v1.2")).thenReturn(Optional.of(guide("v1.2", "ARCHIVED")));
        when(guides.findReadingRecord("u1", "v1.2")).thenReturn(Optional.empty());

        AppResult<TaskGuideView> result = service.taskGuide(CRED, "t3");

        assertTrue(result.success());
        assertEquals("v1.2", result.data().version());
        assertEquals(1, result.data().nonProps().size());
        assertEquals(1, result.data().props().size());
        assertEquals(1, result.data().relations().size());
    }

    @Test
    void taskGuidePrefersExplicitReferenceOverTaskField() {
        when(tasks.findById("t3")).thenReturn(Optional.of(task("v1.2")));
        when(guides.findReference("TASK", "t3")).thenReturn(Optional.of("v1.3"));
        when(guides.findVersion("v1.3")).thenReturn(Optional.of(guide("v1.3", "ACTIVE")));
        when(guides.findReadingRecord("u1", "v1.3")).thenReturn(Optional.empty());

        AppResult<TaskGuideView> result = service.taskGuide(CRED, "t3");

        assertTrue(result.success());
        assertEquals("v1.3", result.data().version());
    }

    @Test
    void confirmGuideRejectsMissingBoundVersionWithClearMessage() {
        when(tasks.findById("t3")).thenReturn(Optional.of(task("v1.1")));
        when(guides.findReference("TASK", "t3")).thenReturn(Optional.empty());
        when(guides.findVersion("v1.1")).thenReturn(Optional.empty());

        AppResult<Void> result = service.confirmGuide(CRED, new ConfirmGuideCommand("t3", true));

        assertFalse(result.success());
        assertTrue(result.message().contains("v1.1"));
        assertTrue(result.message().contains("不存在"));
        verify(guides, never()).saveReadingRecord(any(ReadingRecord.class));
    }

    @Test
    void confirmGuideAcceptsArchivedVersionForOldTask() {
        when(tasks.findById("t3")).thenReturn(Optional.of(task("v1.2")));
        when(guides.findReference("TASK", "t3")).thenReturn(Optional.empty());
        when(guides.findVersion("v1.2")).thenReturn(Optional.of(guide("v1.2", "ARCHIVED")));

        AppResult<Void> result = service.confirmGuide(CRED, new ConfirmGuideCommand("t3", true));

        assertTrue(result.success());
        verify(guides).saveReadingRecord(any(ReadingRecord.class));
    }

    private static AnnotationTask task(String guideVersion) {
        return new AnnotationTask("t3", SystemType.ANNOTATION, "任务", "",
                LocalDateTime.now().plusDays(1), guideVersion, List.of("d1"), List.of("u1"),
                "arbiter", TaskStatus.CUTTING_PENDING, true, "manager",
                LocalDateTime.now(), null);
    }

    private static GuideVersion guide(String version, String status) {
        return new GuideVersion(version, "全部任务", LocalDateTime.now(), "admin", status,
                List.of(new GuideTypeItem("IS", "争议焦点", "非命题")),
                List.of(new GuideTypeItem("SF", "个别事实判断", "事实")),
                List.of(GuideCatalog.relation("S")),
                GuideCatalog.diagramRules(), null);
    }
}
