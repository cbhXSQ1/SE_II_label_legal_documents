package com.seii.legal.function.service;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.common.security.AccountPasswords;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.function.dto.IdentityOptionView;
import com.seii.legal.function.dto.profile.ChangePasswordCommand;
import com.seii.legal.function.dto.profile.ProfileView;
import com.seii.legal.function.dto.profile.UpdateProfileCommand;
import com.seii.legal.rule.identity.IdentityRule;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 个人资料与修改密码：所有登录账号共用，只能操作自己。 */
@Service
public class ProfileAppService {

    private static final int MAX_NAME = 50;
    private static final int MAX_UNIT = 100;

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final IdentityRule identityRule;

    public ProfileAppService(SessionRepository sessionRepository,
                             AccountRepository accountRepository,
                             IdentityRule identityRule) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.identityRule = identityRule;
    }

    @Transactional(readOnly = true)
    public AppResult<ProfileView> profile(String credential) {
        Account account = currentAccount(credential);
        if (account == null) {
            return AppResult.fail("登录已失效，请重新登录");
        }
        return AppResult.ok(view(account, credential));
    }

    @Transactional
    public AppResult<ProfileView> update(String credential, UpdateProfileCommand command) {
        Account account = currentAccount(credential);
        if (account == null) {
            return AppResult.fail("登录已失效，请重新登录");
        }
        if (command == null || command.name() == null || command.name().isBlank()) {
            return AppResult.fail("请填写显示名称");
        }
        String name = command.name().trim();
        String unit = command.unit() == null ? account.unit() : command.unit().trim();
        if (name.length() > MAX_NAME) {
            return AppResult.fail("显示名称不能超过 " + MAX_NAME + " 个字符");
        }
        if (unit != null && unit.length() > MAX_UNIT) {
            return AppResult.fail("单位不能超过 " + MAX_UNIT + " 个字符");
        }
        accountRepository.updateProfile(account.accountId(), name, unit,
                account.accountId(), LocalDateTime.now());
        Account updated = accountRepository.findById(account.accountId()).orElse(account);
        return AppResult.ok(view(updated, credential));
    }

    @Transactional
    public AppResult<Void> changePassword(String credential, ChangePasswordCommand command) {
        Account account = currentAccount(credential);
        if (account == null) {
            return AppResult.fail("登录已失效，请重新登录");
        }
        if (command == null || command.oldPassword() == null || command.oldPassword().isBlank()) {
            return AppResult.fail("请填写原密码");
        }
        if (!AccountPasswords.matches(account.password(), command.oldPassword())) {
            return AppResult.fail("原密码不正确");
        }
        String next = command.newPassword();
        if (next == null || next.length() < 8 || next.length() > 64) {
            return AppResult.fail("新密码长度应为 8-64 位");
        }
        if (!next.matches(".*[A-Za-z].*") || !next.matches(".*\\d.*")) {
            return AppResult.fail("新密码需同时包含字母和数字");
        }
        if (next.equals(command.oldPassword())) {
            return AppResult.fail("新密码不能与原密码相同");
        }
        accountRepository.updatePassword(account.accountId(), next,
                account.accountId(), LocalDateTime.now());
        // 修改密码后所有会话立即失效，包括当前设备；前端提示后跳回登录页。
        sessionRepository.deleteByAccount(account.accountId());
        return AppResult.ok(null);
    }

    private Account currentAccount(String credential) {
        if (credential == null || credential.isBlank()) {
            return null;
        }
        return sessionRepository.findByCredential(credential)
                .flatMap(user -> accountRepository.findById(user.accountId()))
                .filter(account -> account.status() == com.seii.legal.common.enums.AccountStatus.ENABLED)
                .orElse(null);
    }

    private ProfileView view(Account account, String credential) {
        var user = sessionRepository.findByCredential(credential).orElse(null);
        List<IdentityRule.IdentityOption> options = identityRule.availableIdentities(account);
        List<IdentityOptionView> views = options == null ? List.of() : options.stream()
                .map(option -> new IdentityOptionView(
                        option.system(), option.identity(),
                        option.system().displayName(), option.identity().displayName(),
                        option.description()))
                .toList();
        var system = user == null ? null : user.system();
        var identity = user == null ? null : user.identity();
        return new ProfileView(
                account.accountId(), account.account(), account.name(), account.unit(),
                account.roles() == null ? List.of() : account.roles(),
                system, identity,
                system == null ? null : system.displayName(),
                identity == null ? null : identity.displayName(),
                views);
    }
}
