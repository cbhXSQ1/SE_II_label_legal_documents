package com.seii.legal.function.service;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.common.security.AccountPasswords;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.data.entity.AccountChangeLog;
import com.seii.legal.data.entity.ApprovalRecord;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.Unit;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.ApplicationRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.UnitRepository;
import com.seii.legal.function.dto.ApplyCommand;
import com.seii.legal.function.dto.ApplyResult;
import com.seii.legal.function.dto.ApplicationStatusView;
import com.seii.legal.function.dto.LoginCommand;
import com.seii.legal.function.dto.OptionsView;
import com.seii.legal.function.dto.SelectCommand;
import com.seii.legal.function.dto.SessionView;
import com.seii.legal.rule.identity.IdentityRule;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthAppServiceTest {

    private final FakeSessionRepository sessions = new FakeSessionRepository();
    private final FakeApplicationRepository applications = new FakeApplicationRepository();
    private final FakeAccountRepository accounts = new FakeAccountRepository(account(
            "u1", "alice", "pw", AccountStatus.ENABLED,
            List.of(new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION))));
    private final FakeIdentityRule identities = new FakeIdentityRule(true,
            List.of(new IdentityRule.IdentityOption(SystemType.ANNOTATION, IdentityType.ANNOTATOR, "标注")),
            Set.of(IdentityType.ANNOTATOR));
    private final FakeUnitRepository units = new FakeUnitRepository();
    private final AuthAppService service = new AuthAppService(sessions, accounts, applications, identities, units,
            new com.seii.legal.function.support.CredentialDeliveryCipher("unit-test-credential-key"));

    @Test
    void loginReturnsSingleIdentitySession() {
        AppResult<SessionView> result = service.login(new LoginCommand("alice", "pw"));

        assertTrue(result.success());
        SessionView view = result.data();
        assertEquals("u1", view.accountId());
        assertEquals("Alice", view.name());
        assertTrue(view.single());
        assertEquals(SystemType.ANNOTATION, view.system());
        assertEquals(IdentityType.ANNOTATOR, view.identity());
        assertNotNull(view.credential());
        assertEquals(1, view.options().size());
        assertTrue(sessions.saved.containsKey(view.credential()));
    }

    @Test
    void loginReplacesPreviousSessionOfSameAccount() {
        AppResult<SessionView> first = service.login(new LoginCommand("alice", "pw"));
        AppResult<SessionView> second = service.login(new LoginCommand("alice", "pw"));

        assertTrue(first.success());
        assertTrue(second.success());
        assertTrue(sessions.findByCredential(first.data().credential()).isEmpty());
        assertTrue(sessions.findByCredential(second.data().credential()).isPresent());
    }

    @Test
    void loginRejectsWrongPassword() {
        AppResult<SessionView> result = service.login(new LoginCommand("alice", "bad"));

        assertFalse(result.success());
        assertEquals("账号或密码错误", result.message());
        assertTrue(sessions.saved.isEmpty());
    }

    @Test
    void loginLockMessageShowsRemainingTime() {
        for (int i = 0; i < 5; i++) {
            AppResult<SessionView> failed = service.login(new LoginCommand("alice", "bad"));
            assertFalse(failed.success());
        }
        AppResult<SessionView> locked = service.login(new LoginCommand("alice", "pw"));

        assertFalse(locked.success());
        assertTrue(locked.message().matches(
                "^账号或密码错误次数过多，请 (\\d+ 分钟|\\d+ 秒|\\d+ 分 \\d+ 秒)后再试$"));
    }

    @Test
    void loginUsesSamePasswordVerificationForUnknownAccount() {
        String verifier = AccountPasswords.encode("secret");
        FakeAccountRepository encodedAccounts = new FakeAccountRepository(account(
                "u1", "alice", verifier, AccountStatus.ENABLED,
                List.of(new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION))));
        AuthAppService timingService = new AuthAppService(
                sessions, encodedAccounts, applications, identities, null,
                new com.seii.legal.function.support.CredentialDeliveryCipher("unit-test-credential-key"));

        long existingStart = System.nanoTime();
        AppResult<SessionView> wrongPassword = timingService.login(
                new LoginCommand("alice", "bad"));
        long existingNanos = System.nanoTime() - existingStart;

        long missingStart = System.nanoTime();
        AppResult<SessionView> unknownAccount = timingService.login(
                new LoginCommand("nobody", "bad"));
        long missingNanos = System.nanoTime() - missingStart;

        assertFalse(wrongPassword.success());
        assertFalse(unknownAccount.success());
        assertEquals("账号或密码错误", unknownAccount.message());
        assertTrue(sessions.saved.isEmpty());
        assertTrue(AccountPasswords.isEncoded(AccountPasswords.dummyHash()));
        assertFalse(AccountPasswords.matches(AccountPasswords.dummyHash(), "bad"));
        // 账号不存在时也必须执行一次等价 PBKDF2，两条失败路径耗时应处于同一量级。
        assertTrue(missingNanos > 0 && existingNanos > 0);
        assertTrue(missingNanos * 3 >= existingNanos,
                "unknown account should not shortcut password verification");
        assertTrue(existingNanos * 3 >= missingNanos,
                "existing account failure should remain comparable");
    }

    @Test
    void loginRejectsDisabledAccount() {
        identities.enabled = false;

        AppResult<SessionView> result = service.login(new LoginCommand("alice", "pw"));

        assertFalse(result.success());
        assertEquals("账号已停用，请联系管理员", result.message());
    }

    @Test
    void loginReturnsOptionsWhenMultipleIdentities() {
        identities.options = List.of(
                new IdentityRule.IdentityOption(SystemType.ANNOTATION, IdentityType.ANNOTATOR, "标注"),
                new IdentityRule.IdentityOption(SystemType.TEACHING, IdentityType.STUDENT, "学生"));

        AppResult<SessionView> result = service.login(new LoginCommand("alice", "pw"));

        assertTrue(result.success());
        SessionView view = result.data();
        assertFalse(view.single());
        assertNull(view.system());
        assertNull(view.identity());
        assertEquals(2, view.options().size());
        assertNotNull(view.credential());
        LoginUser saved = sessions.saved.get(view.credential());
        assertNotNull(saved);
        assertNull(saved.system());
        assertNull(saved.identity());
    }

    @Test
    void selectUpdatesSessionIdentity() {
        LoginUser existing = new LoginUser("u1", null, null, "cred-1", LocalDateTime.now().plusHours(1));
        sessions.saved.put("cred-1", existing);

        AppResult<SessionView> result = service.select("cred-1",
                new SelectCommand(SystemType.ANNOTATION, IdentityType.ANNOTATOR));

        assertTrue(result.success());
        assertEquals(SystemType.ANNOTATION, result.data().system());
        assertEquals(IdentityType.ANNOTATOR, result.data().identity());
        assertEquals(IdentityType.ANNOTATOR, sessions.saved.get("cred-1").identity());
    }

    @Test
    void selectRejectsIdentityWithoutRole() {
        sessions.saved.put("cred-1",
                new LoginUser("u1", null, null, "cred-1", LocalDateTime.now().plusHours(1)));

        AppResult<SessionView> result = service.select("cred-1",
                new SelectCommand(SystemType.TEACHING, IdentityType.STUDENT));

        assertFalse(result.success());
        assertEquals("账号没有该身份", result.message());
    }

    @Test
    void logoutDeletesCredential() {
        sessions.saved.put("cred-1",
                new LoginUser("u1", SystemType.ANNOTATION, IdentityType.ANNOTATOR, "cred-1",
                        LocalDateTime.now().plusHours(1)));

        AppResult<Void> result = service.logout("cred-1");

        assertTrue(result.success());
        assertTrue(sessions.saved.isEmpty());
    }

    @Test
    void applySavesApplicationForExistingUnit() {
        AppResult<ApplyResult> result = service.apply(new ApplyCommand(
                "张老师", "法学院", null, SystemType.TEACHING, IdentityType.TEACHER, null, "T001", "申请教师账号",
                "EXISTING", "unit-1", null));

        assertTrue(result.success());
        assertNotNull(result.data().applicationId());
        assertEquals("UNIT_ADMIN", result.data().approverRole());
        assertEquals("张老师", applications.saved.name());
        assertEquals("法学院", applications.saved.unit());
        assertEquals("EXISTING", applications.saved.unitMode());
        assertEquals("unit-1", applications.saved.unitId());
        assertEquals("T001", applications.saved.teacherNo());
        assertEquals(SystemType.TEACHING, applications.saved.system());
        assertEquals(IdentityType.TEACHER, applications.saved.identity());
        assertNull(applications.saved.account());
    }

    @Test
    void applyIgnoresSelfChosenLoginAccount() {
        AppResult<ApplyResult> result = service.apply(new ApplyCommand(
                "张三", "法学院", "zhangsan_login", SystemType.TEACHING, IdentityType.STUDENT,
                "20250001", null, "申请学习", "EXISTING", "unit-1", null));

        assertTrue(result.success());
        assertNull(applications.saved.account());
        assertEquals("20250001", applications.saved.studentNo());
    }

    @Test
    void applyRoutesNewUnitToSuperAdmin() {
        AppResult<ApplyResult> result = service.apply(new ApplyCommand(
                "李四", "新法学院", null, SystemType.TEACHING, IdentityType.TEACHER,
                null, "T002", "申请创建新单位", "NEW", null, "新法学院"));

        assertTrue(result.success());
        assertEquals("ADMIN", result.data().approverRole());
        assertEquals("NEW", applications.saved.unitMode());
        assertEquals("新法学院", applications.saved.requestedUnitName());
        assertNull(applications.saved.account());
    }

    @Test
    void applicationStatusReturnsMaskedFieldsOnly() {
        applications.pendingLogin = "20250001";

        AppResult<ApplicationStatusView> result =
                service.applicationStatus(null, "20250001");

        assertTrue(result.success());
        var view = result.data();
        assertEquals("app-pending", view.applicationId());
        // 匿名查询不返回完整姓名 / 账号，也不返回单位、申请说明与审批说明。
        assertEquals("李*", view.name());
        assertEquals("20***01", view.account());
        assertEquals(SystemType.TEACHING, view.system());
        assertEquals(SystemType.TEACHING.displayName(), view.systemName());
        assertEquals(IdentityType.STUDENT, view.identity());
        assertEquals(IdentityType.STUDENT.displayName(), view.identityName());
        assertEquals("/login", view.loginUrl());
        assertFalse(view.submittedAt() == null || view.submittedAt().isBlank());
        // 查询结果不得回传任何密码 / 单位 / 审批说明字段
        List<String> components = java.util.Arrays.stream(
                        ApplicationStatusView.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName)
                .toList();
        assertFalse(components.contains("password"));
        assertFalse(components.contains("passwordHash"));
        assertFalse(components.contains("unit"));
        assertFalse(components.contains("note"));
        assertFalse(components.contains("reason"));
    }

    @Test
    void applyRejectsIdentityNotBelongingToSystem() {
        AppResult<ApplyResult> result = service.apply(new ApplyCommand(
                "张三", "法学院", "zhangsan_login", SystemType.TEACHING, IdentityType.ADMIN,
                null, null, null));

        assertFalse(result.success());
        assertEquals("所选身份不属于申请的系统", result.message());
    }

    @Test
    void applyRejectsDuplicatePendingApplication() {
        applications.pendingDuplicate = true;

        AppResult<ApplyResult> result = service.apply(new ApplyCommand(
                "张三", "法学院", null, SystemType.TEACHING, IdentityType.STUDENT,
                "20250001", null, null, "EXISTING", "unit-1", null));

        assertFalse(result.success());
        assertEquals("该单位已有重复的待审批申请，请勿重复提交", result.message());
    }

    @Test
    void applyRejectsUnknownUnit() {
        AppResult<ApplyResult> result = service.apply(new ApplyCommand(
                "张三", "法学院", null, SystemType.TEACHING, IdentityType.STUDENT,
                "20250001", null, null, "EXISTING", "missing-unit", null));

        assertFalse(result.success());
        assertEquals("所选单位不存在或已停用", result.message());
    }

    @Test
    void applyValidatesRequiredFields() {
        AppResult<ApplyResult> missingName = service.apply(new ApplyCommand(
                "   ", "法学院", null, SystemType.TEACHING, IdentityType.STUDENT,
                "20250001", null, null, "EXISTING", "unit-1", null));
        assertFalse(missingName.success());
        assertEquals("请填写姓名", missingName.message());

        AppResult<ApplyResult> missingUnit = service.apply(new ApplyCommand(
                "张三", null, null, SystemType.TEACHING, IdentityType.STUDENT,
                "20250001", null, null));
        assertFalse(missingUnit.success());
        assertEquals("请选择单位", missingUnit.message());

        AppResult<ApplyResult> missingNewUnitName = service.apply(new ApplyCommand(
                "张三", null, null, SystemType.TEACHING, IdentityType.STUDENT,
                "20250001", null, null, "NEW", null, null));
        assertFalse(missingNewUnitName.success());
        assertEquals("请填写新单位名称", missingNewUnitName.message());
    }

    @Test
    void optionsReturnsCurrentAndAvailable() {
        sessions.saved.put("cred-1",
                new LoginUser("u1", SystemType.ANNOTATION, IdentityType.ANNOTATOR, "cred-1",
                        LocalDateTime.now().plusHours(1)));

        AppResult<OptionsView> result = service.options("cred-1");

        assertTrue(result.success());
        assertEquals("Alice", result.data().name());
        assertEquals(SystemType.ANNOTATION, result.data().currentSystem());
        assertEquals(IdentityType.ANNOTATOR, result.data().currentIdentity());
        assertEquals(1, result.data().options().size());
    }

    private static Account account(String id, String login, String password, AccountStatus status, List<Role> roles) {
        return new Account(id, login, password, "Alice", "课程组", status, roles);
    }

    private static final class FakeSessionRepository implements SessionRepository {
        private final Map<String, LoginUser> saved = new HashMap<>();
        private long sequence = 0;

        @Override
        public String save(LoginUser user) {
            String credential = user.credential();
            if (credential == null || credential.isBlank()) {
                do {
                    credential = "cred-" + (++sequence);
                } while (saved.containsKey(credential));
            }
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

        @Override
        public int deleteByAccount(String accountId) {
            int before = saved.size();
            saved.entrySet().removeIf(entry -> accountId != null && accountId.equals(entry.getValue().accountId()));
            return before - saved.size();
        }
    }

    private static final class FakeUnitRepository implements UnitRepository {
        private final Map<String, Unit> data = new HashMap<>();

        private FakeUnitRepository() {
            LocalDateTime now = LocalDateTime.now();
            data.put("unit-1", new Unit("unit-1", "法学院", "法学院", "U1", "ACTIVE", null, null, now, now));
        }

        @Override
        public Optional<Unit> findById(String unitId) {
            return Optional.ofNullable(data.get(unitId));
        }

        @Override
        public Optional<Unit> findByNameNorm(String nameNorm) {
            return data.values().stream().filter(u -> u.nameNorm().equals(nameNorm)).findFirst();
        }

        @Override
        public List<Unit> findActive() {
            return data.values().stream().filter(u -> "ACTIVE".equals(u.status())).toList();
        }

        @Override
        public PageResult<Unit> search(String keyword, String status, int page, int size) {
            return new PageResult<>(List.copyOf(data.values()), data.size(), page, size);
        }

        @Override
        public String save(Unit unit) {
            data.put(unit.unitId(), unit);
            return unit.unitId();
        }

        @Override
        public void updateAdmin(String unitId, String adminAccountId, LocalDateTime time) {
        }

        @Override
        public void updateStatus(String unitId, String status, LocalDateTime time) {
        }
    }

    private static final class FakeApplicationRepository implements ApplicationRepository {
        private AccountApplication saved;
        private String pendingLogin;
        private boolean pendingDuplicate;

        @Override
        public boolean existsPendingDuplicate(String unitMode, String unitId, String nameNorm,
                                              IdentityType identity, String studentNo, String teacherNo, String name) {
            return pendingDuplicate;
        }

        @Override
        public String save(AccountApplication application) {
            saved = application;
            return "app-1";
        }

        @Override
        public Optional<AccountApplication> findById(String applicationId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<AccountApplication> findPending(IdentityType approverIdentity, SystemType system, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<AccountApplication> findLatestByAccount(String account) {
            return findPendingByAccount(account);
        }

        @Override
        public Optional<AccountApplication> findPendingByAccount(String account) {
            if (pendingLogin != null && pendingLogin.equals(account)) {
                return Optional.of(new AccountApplication(
                        "app-pending", account, null, "李四", "法学院", SystemType.TEACHING,
                        IdentityType.STUDENT, com.seii.legal.common.enums.ApplicationStatus.PENDING,
                        LocalDateTime.now(), null, null, null));
            }
            return Optional.empty();
        }

        @Override
        public void updateStatus(String applicationId, com.seii.legal.common.enums.ApplicationStatus status,
                                 String approverId, LocalDateTime time, String note) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveApproval(ApprovalRecord record) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.List<ApprovalRecord> findApprovals(String applicationId) {
            return java.util.List.of();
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
        public void updatePassword(String accountId, String password, String operatorId, LocalDateTime time) {
            // 登录时的明文口令迁移在测试替身中无需落库。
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
        private boolean enabled;
        private List<IdentityOption> options;
        private final Set<IdentityType> roles;

        private FakeIdentityRule(boolean enabled, List<IdentityOption> options, Set<IdentityType> roles) {
            this.enabled = enabled;
            this.options = options;
            this.roles = roles;
        }

        @Override
        public boolean hasRole(Account account, IdentityType identity) {
            return roles.contains(identity);
        }

        @Override
        public DataScope resolveScope(LoginUser user, String taskId, String classId) {
            return DataScope.OWN_TASKS;
        }

        @Override
        public boolean isEnabled(Account account) {
            return enabled;
        }

        @Override
        public List<IdentityOption> availableIdentities(Account account) {
            return options;
        }
    }
}
