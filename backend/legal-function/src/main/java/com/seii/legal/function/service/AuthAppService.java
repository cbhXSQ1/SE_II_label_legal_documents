package com.seii.legal.function.service;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.data.entity.Unit;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.ApplicationRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.UnitRepository;
import com.seii.legal.function.dto.ApplyCommand;
import com.seii.legal.function.dto.ApplyResult;
import com.seii.legal.function.dto.ApplicationStatusView;
import com.seii.legal.function.dto.IdentityOptionView;
import com.seii.legal.function.dto.LoginCommand;
import com.seii.legal.function.dto.OptionsView;
import com.seii.legal.function.dto.SelectCommand;
import com.seii.legal.function.dto.SessionView;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.function.support.CredentialDeliveryCipher;
import com.seii.legal.function.support.UnitNameNormalizer;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import com.seii.legal.common.security.AccountPasswords;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthAppService {

    private static final int SESSION_HOURS = 8;
    private static final int MAX_NAME_LENGTH = 50;
    private static final int MAX_UNIT_LENGTH = 100;
    private static final int MAX_NOTE_LENGTH = 500;
    private static final int MAX_ACCOUNT_LENGTH = 64;
    private static final String NUMBER_PATTERN = "[A-Za-z0-9_-]{1," + MAX_ACCOUNT_LENGTH + "}";
    private static final Set<IdentityType> FORBIDDEN_APPLY_IDENTITIES =
            Set.of(IdentityType.ADMIN, IdentityType.UNIT_ADMIN, IdentityType.TEACHING_ADMIN);

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final ApplicationRepository applicationRepository;
    private final IdentityRule identityRule;
    private final UnitRepository unitRepository;

    @Autowired
    public AuthAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            ApplicationRepository applicationRepository,
            IdentityRule identityRule,
            UnitRepository unitRepository) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.applicationRepository = applicationRepository;
        this.identityRule = identityRule;
        this.unitRepository = unitRepository;
    }

    public AuthAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            ApplicationRepository applicationRepository,
            IdentityRule identityRule) {
        this(sessionRepository, accountRepository, applicationRepository, identityRule, null);
    }

    private static final int MAX_FAILURES = 5;
    private static final java.time.Duration LOCK_DURATION = java.time.Duration.ofMinutes(5);
    private final java.util.Map<String, LoginAttempt> loginAttempts = new java.util.concurrent.ConcurrentHashMap<>();

    private record LoginAttempt(int failures, LocalDateTime lockedUntil) {
    }

    private static String remainingLockText(LocalDateTime now, LocalDateTime lockedUntil) {
        long millis = java.time.Duration.between(now, lockedUntil).toMillis();
        long totalSeconds = Math.max(1, (millis + 999) / 1000);
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        if (minutes > 0) {
            return seconds > 0 ? minutes + " 分 " + seconds + " 秒" : minutes + " 分钟";
        }
        return seconds + " 秒";
    }

    @Transactional
    public AppResult<SessionView> login(LoginCommand command) {
        if (command.account() == null || command.account().isBlank()
                || command.password() == null || command.password().isBlank()) {
            return AppResult.fail("账号或密码错误");
        }
        String attemptKey = command.account().trim().toLowerCase(java.util.Locale.ROOT);
        LoginAttempt attempt = loginAttempts.get(attemptKey);
        LocalDateTime now = LocalDateTime.now();
        if (attempt != null && attempt.lockedUntil() != null
                && attempt.lockedUntil().isAfter(now)) {
            return AppResult.fail("账号或密码错误次数过多，请 "
                    + remainingLockText(now, attempt.lockedUntil()) + "后再试");
        }
        Account account = accountRepository.findByAccount(command.account()).orElse(null);
        // 账号不存在时也对假哈希做一次等价校验，保持与“密码错误”近似恒时；
        // 外部错误文案与状态不变，避免泄露账号是否存在。
        String storedPassword = account == null ? AccountPasswords.dummyHash() : account.password();
        boolean passwordMatched = AccountPasswords.matches(storedPassword, command.password());
        if (account == null || !passwordMatched) {
            loginAttempts.compute(attemptKey, (key, previous) -> {
                int failures = (previous == null ? 0 : previous.failures()) + 1;
                return failures >= MAX_FAILURES
                        ? new LoginAttempt(failures, LocalDateTime.now().plus(LOCK_DURATION))
                        : new LoginAttempt(failures, null);
            });
            return AppResult.fail("账号或密码错误");
        }
        loginAttempts.remove(attemptKey);
        if (!AccountPasswords.isEncoded(account.password())) {
            // 历史明文口令一次性迁移：成功登录后立即改写为 PBKDF2 哈希，数据库不再保留明文。
            accountRepository.updatePassword(
                    account.accountId(), command.password(), account.accountId(), LocalDateTime.now());
        }
        if (!identityRule.isEnabled(account)) {
            return AppResult.fail("账号已停用，请联系管理员");
        }
        List<IdentityRule.IdentityOption> options = availableOptions(account);
        if (options.isEmpty()) {
            return AppResult.fail("没有可进入的系统，请联系管理员");
        }
        boolean single = options.size() == 1;
        IdentityRule.IdentityOption only = single ? options.get(0) : null;
        // 锁定账号行，串行化同一账号的并发登录；随后清理旧会话，保证同一账号同一时间只有一个有效页面。
        accountRepository.findByAccountForUpdate(account.account());
        sessionRepository.deleteByAccount(account.accountId());
        LoginUser session = new LoginUser(
                account.accountId(),
                single ? only.system() : null,
                single ? only.identity() : null,
                null,
                LocalDateTime.now().plusHours(SESSION_HOURS));
        String credential = sessionRepository.save(session);
        List<IdentityOptionView> views = options.stream().map(AuthAppService::toView).toList();
        return AppResult.ok(new SessionView(
                credential,
                account.accountId(),
                account.name(),
                account.unit(),
                single ? only.system() : null,
                single ? only.identity() : null,
                single ? only.system().displayName() : null,
                single ? only.identity().displayName() : null,
                single,
                views),
                single ? List.of("进入首页") : List.of("选择系统与身份"));
    }

    @Transactional
    public AppResult<SessionView> select(String credential, SelectCommand command) {
        LoginUser user = sessionRepository.findByCredential(credential)
                .orElseThrow(() -> new AuthException("登录已失效，请重新登录"));
        Account account = accountRepository.findById(user.accountId())
                .orElseThrow(() -> new AuthException("账号不存在"));
        List<IdentityRule.IdentityOption> options = availableOptions(account);
        IdentityRule.IdentityOption selected = options.stream()
                .filter(option -> option.system() == command.system() && option.identity() == command.identity())
                .findFirst()
                .orElse(null);
        if (selected == null || !identityRule.hasRole(account, command.identity())) {
            return AppResult.fail("账号没有该身份");
        }
        LoginUser updated = new LoginUser(
                user.accountId(),
                command.system(),
                command.identity(),
                user.credential(),
                user.expiresAt());
        String savedCredential = sessionRepository.save(updated);
        List<IdentityOptionView> views = options.stream().map(AuthAppService::toView).toList();
        return AppResult.ok(new SessionView(
                savedCredential,
                account.accountId(),
                account.name(),
                account.unit(),
                command.system(),
                command.identity(),
                command.system().displayName(),
                command.identity().displayName(),
                options.size() == 1,
                views),
                List.of("进入首页"));
    }

    @Transactional
    public AppResult<Void> logout(String credential) {
        sessionRepository.delete(credential);
        return AppResult.ok(null);
    }

    @Transactional(readOnly = true)
    public AppResult<ApplicationStatusView> applicationStatus(String applicationId, String account) {
        return applicationStatus(applicationId, account, null);
    }

    /**
     * 查询申请状态。
     * 新流程必须用「申请编号 + 姓名」核对身份后才能查看审批结果以及后端生成的登录账号、初始密码；
     * 旧的 account 查询仅保留兼容（不返回交付凭证）。
     */
    @Transactional(readOnly = true)
    public AppResult<ApplicationStatusView> applicationStatus(String applicationId, String account, String name) {
        String id = trimToNull(applicationId);
        String verifiedName = trimToNull(name);
        if (id != null) {
            AccountApplication app = applicationRepository.findById(id).orElse(null);
            if (app == null) {
                return AppResult.fail("未找到匹配的申请记录，请检查申请编号和姓名");
            }
            if (verifiedName == null) {
                return AppResult.fail("请填写申请编号和姓名查询申请结果");
            }
            if (app.name() == null || !app.name().trim().equals(verifiedName)) {
                return AppResult.fail("未找到匹配的申请记录，请检查申请编号和姓名");
            }
            String unitName = app.unit();
            if (app.createdUnitId() != null && !app.createdUnitId().isBlank() && unitRepository != null) {
                unitName = unitRepository.findById(app.createdUnitId()).map(Unit::name).orElse(unitName);
            }
            String initialPassword = null;
            if (app.status() == ApplicationStatus.APPROVED && app.deliverySecret() != null
                    && !app.deliverySecret().isBlank()) {
                initialPassword = CredentialDeliveryCipher.decrypt(app.deliverySecret());
            }
            return AppResult.ok(ApplicationStatusView.of(app, unitName, true, initialPassword));
        }
        if (account != null && !account.isBlank()) {
            AccountApplication app = applicationRepository.findLatestByAccount(account.trim()).orElse(null);
            if (app != null) {
                return AppResult.ok(ApplicationStatusView.of(app));
            }
        }
        return AppResult.fail("未找到匹配的申请记录，请检查申请编号和姓名");
    }

    @Transactional
    public AppResult<ApplyResult> apply(ApplyCommand command) {
        if (command == null) {
            return AppResult.fail("请填写申请信息");
        }
        String name = trimToNull(command.name());
        String studentNo = trimToNull(command.studentNo());
        String teacherNo = trimToNull(command.teacherNo());
        String note = trimToNull(command.note());

        if (name == null) {
            return AppResult.fail("请填写姓名");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            return AppResult.fail("姓名不能超过 " + MAX_NAME_LENGTH + " 个字符");
        }
        if (note != null && note.length() > MAX_NOTE_LENGTH) {
            return AppResult.fail("说明不能超过 " + MAX_NOTE_LENGTH + " 个字符");
        }
        if (command.identity() == null) {
            return AppResult.fail("请选择申请身份");
        }
        if (command.system() != null && !command.identity().belongsTo(command.system())) {
            return AppResult.fail("所选身份不属于申请的系统");
        }
        if (FORBIDDEN_APPLY_IDENTITIES.contains(command.identity())) {
            return AppResult.fail("管理员身份不能自助申请，请联系现有管理员");
        }
        SystemType system = command.identity().defaultSystem();
        if (studentNo != null && !studentNo.matches(NUMBER_PATTERN)) {
            return AppResult.fail("学号格式不正确，只能包含字母、数字、下划线或短横线");
        }
        if (teacherNo != null && !teacherNo.matches(NUMBER_PATTERN)) {
            return AppResult.fail("工号格式不正确，只能包含字母、数字、下划线或短横线");
        }
        if (command.identity() == IdentityType.STUDENT && studentNo == null) {
            return AppResult.fail("请填写学号");
        }
        if (command.identity() == IdentityType.TEACHER && teacherNo == null) {
            return AppResult.fail("请填写工号");
        }

        String rawMode = trimToNull(command.unitMode());
        String mode;
        if (rawMode == null) {
            // 兼容按字段推断：传了 unitId 视为已有单位，传了 newUnitName 视为新单位
            if (trimToNull(command.unitId()) != null) mode = AccountApplication.UNIT_MODE_EXISTING;
            else if (trimToNull(command.newUnitName()) != null) mode = AccountApplication.UNIT_MODE_NEW;
            else mode = null;
        } else {
            mode = rawMode.toUpperCase(Locale.ROOT);
        }

        String unitId = null;
        String unitDisplay;
        String requestedUnitName = null;
        String requestedUnitNameNorm = null;
        String approverRole;
        String approverHint;
        if (AccountApplication.UNIT_MODE_EXISTING.equals(mode)) {
            unitId = trimToNull(command.unitId());
            if (unitId == null) {
                return AppResult.fail("请选择单位");
            }
            Unit unit = unitRepository == null ? null : unitRepository.findById(unitId).orElse(null);
            if (unit == null || !Unit.STATUS_ACTIVE.equals(unit.status())) {
                return AppResult.fail("所选单位不存在或已停用");
            }
            unitDisplay = unit.name();
            approverRole = IdentityType.UNIT_ADMIN.name();
            approverHint = "由「" + unit.name() + "」单位管理员审批";
            if (applicationRepository.existsPendingDuplicate(AccountApplication.UNIT_MODE_EXISTING,
                    unit.unitId(), null, command.identity(), studentNo, teacherNo, name)) {
                return AppResult.fail("该单位已有重复的待审批申请，请勿重复提交");
            }
        } else if (AccountApplication.UNIT_MODE_NEW.equals(mode)) {
            String newName = trimToNull(command.newUnitName());
            if (newName == null) newName = trimToNull(command.unit());
            if (newName == null) {
                return AppResult.fail("请填写新单位名称");
            }
            if (newName.length() > MAX_UNIT_LENGTH) {
                return AppResult.fail("单位名称不能超过 " + MAX_UNIT_LENGTH + " 个字符");
            }
            requestedUnitName = newName;
            requestedUnitNameNorm = UnitNameNormalizer.normalize(newName);
            if (unitRepository != null && unitRepository.findByNameNorm(requestedUnitNameNorm).isPresent()) {
                return AppResult.fail("该单位已存在，请直接选择该单位");
            }
            if (applicationRepository.findPendingNewUnit(requestedUnitNameNorm).isPresent()
                    || applicationRepository.existsPendingDuplicate(AccountApplication.UNIT_MODE_NEW,
                    null, requestedUnitNameNorm, command.identity(), studentNo, teacherNo, name)) {
                return AppResult.fail("该单位正在申请创建中，请等待审批，勿重复提交");
            }
            unitDisplay = newName;
            approverRole = IdentityType.ADMIN.name();
            approverHint = "由总管理员审批，并决定是否创建新单位";
        } else {
            return AppResult.fail("请选择单位");
        }

        // 登录账号一律由后端在审批通过时生成，这里不接收、也不保存申请人自选的 login_name。
        AccountApplication application = new AccountApplication(
                null,
                null,
                null,
                name,
                unitDisplay,
                system,
                command.identity(),
                ApplicationStatus.PENDING,
                LocalDateTime.now(),
                null,
                null,
                note,
                mode,
                unitId,
                requestedUnitName,
                requestedUnitNameNorm,
                studentNo,
                teacherNo,
                null,
                null,
                null);
        String applicationId = applicationRepository.save(application);
        return AppResult.ok(new ApplyResult(applicationId, approverRole, approverHint));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Transactional(readOnly = true)
    public AppResult<OptionsView> options(String credential) {
        LoginUser user = sessionRepository.findByCredential(credential)
                .orElseThrow(() -> new AuthException("登录已失效，请重新登录"));
        Account account = accountRepository.findById(user.accountId())
                .orElseThrow(() -> new AuthException("账号不存在"));
        List<IdentityOptionView> views = availableOptions(account).stream()
                .map(AuthAppService::toView)
                .toList();
        return AppResult.ok(new OptionsView(account.name(), views, user.system(), user.identity()));
    }

    private List<IdentityRule.IdentityOption> availableOptions(Account account) {
        List<IdentityRule.IdentityOption> options = identityRule.availableIdentities(account);
        return options == null ? List.of() : options;
    }

    private static IdentityOptionView toView(IdentityRule.IdentityOption option) {
        return new IdentityOptionView(
                option.system(),
                option.identity(),
                option.system().displayName(),
                option.identity().displayName(),
                option.description());
    }
}
