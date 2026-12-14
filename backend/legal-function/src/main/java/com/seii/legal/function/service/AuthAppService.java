package com.seii.legal.function.service;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.ApplicationRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.function.dto.ApplyCommand;
import com.seii.legal.function.dto.ApplyResult;
import com.seii.legal.function.dto.ApplicationStatusView;
import com.seii.legal.function.dto.IdentityOptionView;
import com.seii.legal.function.dto.LoginCommand;
import com.seii.legal.function.dto.OptionsView;
import com.seii.legal.function.dto.SelectCommand;
import com.seii.legal.function.dto.SessionView;
import com.seii.legal.rule.identity.IdentityRule;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import com.seii.legal.common.security.AccountPasswords;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthAppService {

    private static final int SESSION_HOURS = 8;
    private static final int MAX_NAME_LENGTH = 50;
    private static final int MAX_UNIT_LENGTH = 100;
    private static final int MAX_NOTE_LENGTH = 500;
    private static final int MAX_ACCOUNT_LENGTH = 64;
    private static final String ACCOUNT_PATTERN = "[A-Za-z0-9_.-]{3," + MAX_ACCOUNT_LENGTH + "}";
    private static final String NUMBER_PATTERN = "[A-Za-z0-9_-]{1," + MAX_ACCOUNT_LENGTH + "}";

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final ApplicationRepository applicationRepository;
    private final IdentityRule identityRule;

    public AuthAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            ApplicationRepository applicationRepository,
            IdentityRule identityRule) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.applicationRepository = applicationRepository;
        this.identityRule = identityRule;
    }

    private static final int MAX_FAILURES = 5;
    private static final java.time.Duration LOCK_DURATION = java.time.Duration.ofMinutes(5);
    private final java.util.Map<String, LoginAttempt> loginAttempts = new java.util.concurrent.ConcurrentHashMap<>();

    private record LoginAttempt(int failures, LocalDateTime lockedUntil) {
    }

    @Transactional
    public AppResult<SessionView> login(LoginCommand command) {
        if (command.account() == null || command.account().isBlank()
                || command.password() == null || command.password().isBlank()) {
            return AppResult.fail("账号或密码错误");
        }
        String attemptKey = command.account().trim().toLowerCase(java.util.Locale.ROOT);
        LoginAttempt attempt = loginAttempts.get(attemptKey);
        if (attempt != null && attempt.lockedUntil() != null
                && attempt.lockedUntil().isAfter(LocalDateTime.now())) {
            return AppResult.fail("账号或密码错误次数过多，请稍后再试");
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
        AccountApplication app = null;
        if (applicationId != null && !applicationId.isBlank()) {
            app = applicationRepository.findById(applicationId.trim()).orElse(null);
        } else if (account != null && !account.isBlank()) {
            app = applicationRepository.findLatestByAccount(account.trim()).orElse(null);
        }
        if (app == null) {
            // 两种查询方式使用同一提示，避免通过响应差异枚举账号是否存在。
            return AppResult.fail("未找到匹配的申请记录，请检查申请编号或登录账号");
        }
        return AppResult.ok(ApplicationStatusView.of(app));
    }

    @Transactional
    public AppResult<ApplyResult> apply(ApplyCommand command) {
        if (command == null) {
            return AppResult.fail("请填写申请信息");
        }
        String name = trimToNull(command.name());
        String unit = trimToNull(command.unit());
        String requestedAccount = trimToNull(command.account());
        String studentNo = trimToNull(command.studentNo());
        String teacherNo = trimToNull(command.teacherNo());
        String note = trimToNull(command.note());

        if (name == null) {
            return AppResult.fail("请填写姓名");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            return AppResult.fail("姓名不能超过 " + MAX_NAME_LENGTH + " 个字符");
        }
        if (unit == null) {
            return AppResult.fail("请填写单位");
        }
        if (unit.length() > MAX_UNIT_LENGTH) {
            return AppResult.fail("单位不能超过 " + MAX_UNIT_LENGTH + " 个字符");
        }
        if (note != null && note.length() > MAX_NOTE_LENGTH) {
            return AppResult.fail("说明不能超过 " + MAX_NOTE_LENGTH + " 个字符");
        }
        if (command.system() == null) {
            return AppResult.fail("请选择申请系统");
        }
        if (command.identity() == null) {
            return AppResult.fail("请选择申请身份");
        }
        if (!command.identity().belongsTo(command.system())) {
            return AppResult.fail("所选身份不属于申请的系统");
        }
        if (command.identity() == IdentityType.ADMIN
                || command.identity() == IdentityType.TEACHING_ADMIN) {
            // 高权限身份不能通过公开申请自助获得，只能由现有管理员在账号管理中显式创建/授予。
            return AppResult.fail("管理员身份不能自助申请，请联系现有管理员");
        }
        if (requestedAccount != null && !requestedAccount.matches(ACCOUNT_PATTERN)) {
            return AppResult.fail("登录账号格式不正确，需为 3-" + MAX_ACCOUNT_LENGTH + " 位字母、数字、下划线、点或短横线");
        }
        if (studentNo != null && !studentNo.matches(NUMBER_PATTERN)) {
            return AppResult.fail("学号格式不正确，只能包含字母、数字、下划线或短横线");
        }
        if (teacherNo != null && !teacherNo.matches(NUMBER_PATTERN)) {
            return AppResult.fail("工号格式不正确，只能包含字母、数字、下划线或短横线");
        }
        if (requestedAccount == null) {
            if (command.identity() == IdentityType.STUDENT && studentNo == null) {
                return AppResult.fail("请填写学号或登录账号");
            }
            if (command.identity() == IdentityType.TEACHER && teacherNo == null) {
                return AppResult.fail("请填写工号或登录账号");
            }
        }

        String login = requestedAccount != null ? requestedAccount
                : studentNo != null ? studentNo
                : teacherNo != null ? teacherNo
                : "u_" + UUID.randomUUID().toString().substring(0, 8);

        if (accountRepository.findByAccount(login).isPresent()) {
            // 统一措辞，不暴露“该登录名是否已注册”，避免申请接口成为账号枚举器。
            return AppResult.fail("该登录账号暂不可用，请更换账号或联系管理员");
        }
        for (String candidate : Arrays.asList(requestedAccount, studentNo, teacherNo, login)) {
            if (candidate != null && applicationRepository.findPendingByAccount(candidate).isPresent()) {
                return AppResult.fail("已有待审批申请，请勿重复提交");
            }
        }

        AccountApplication application = new AccountApplication(
                null,
                login,
                null,
                name,
                unit,
                command.system(),
                command.identity(),
                ApplicationStatus.PENDING,
                LocalDateTime.now(),
                null,
                null,
                note);
        String applicationId = applicationRepository.save(application);
        return AppResult.ok(new ApplyResult(applicationId));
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
