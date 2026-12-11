package com.seii.legal.function.service;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.function.dto.publicquery.GuideCurrentView;
import com.seii.legal.function.dto.publicquery.GuideListResult;
import com.seii.legal.function.dto.publicquery.GuideVersionView;
import com.seii.legal.function.dto.publicquery.UserListResult;
import com.seii.legal.function.dto.publicquery.UserView;
import com.seii.legal.function.support.FunctionHelpers;
import com.seii.legal.function.support.GuideVersionRegistry;
import com.seii.legal.rule.identity.IdentityRule;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PublicQueryAppService {

    /** 可在人员名单中出现的业务身份：管理类身份不作为被选人。 */
    private static final Set<IdentityType> ALL_PEOPLE = EnumSet.complementOf(
            EnumSet.of(IdentityType.ADMIN, IdentityType.TEACHING_ADMIN, IdentityType.TASK_MANAGER));
    private static final Set<IdentityType> ANNOTATION_PEOPLE =
            Set.of(IdentityType.ANNOTATOR, IdentityType.ARBITER, IdentityType.EXPERT);
    private static final Set<IdentityType> TEACHING_PEOPLE =
            Set.of(IdentityType.TEACHER, IdentityType.STUDENT);

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final GuideVersionRegistry guideVersionRegistry;
    private final IdentityRule identityRule;

    public PublicQueryAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            GuideVersionRegistry guideVersionRegistry,
            IdentityRule identityRule) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.guideVersionRegistry = guideVersionRegistry;
        this.identityRule = identityRule;
    }

    @Transactional(readOnly = true)
    public AppResult<UserListResult> listUsers(
            String credential,
            String keyword,
            IdentityType identity,
            int page,
            int size) {
        Auth auth = authenticate(credential);
        if (auth.failure() != null) {
            return AppResult.fail(auth.failure());
        }
        if (auth.user().identity() == null
                || !identityRule.hasRole(auth.account(), auth.user().identity())) {
            return AppResult.fail("当前身份不能查询人员名单");
        }
        Set<IdentityType> queryable = queryableIdentities(auth.user().identity());
        if (queryable.isEmpty()) {
            return AppResult.fail("当前身份不能查询人员名单");
        }
        if (identity == null && !queryable.equals(ALL_PEOPLE)) {
            return AppResult.fail("请选择要查询的人员身份");
        }
        if (identity != null && !queryable.contains(identity)) {
            return AppResult.fail("当前身份不能查询" + identity.displayName());
        }
        int safePage = FunctionHelpers.normalizePage(page);
        int safeSize = FunctionHelpers.normalizeSize(size);
        PageResult<Account> found = identity == null
                ? accountRepository.search(keyword, safePage, safeSize)
                : accountRepository.search(keyword, identity, safePage, safeSize);
        if (found == null) {
            return AppResult.ok(new UserListResult(List.of(), 0, safePage, safeSize));
        }
        List<UserView> users = found.records().stream()
                .filter(account -> account.status() == AccountStatus.ENABLED)
                .map(account -> new UserView(
                        account.accountId(),
                        account.name(),
                        identityOf(account, identity)))
                .toList();
        return AppResult.ok(new UserListResult(users, users.size(), found.page(), found.size()));
    }

    @Transactional(readOnly = true)
    public AppResult<GuideListResult> listGuides(String credential) {
        Auth auth = authenticate(credential);
        if (auth.failure() != null) {
            return AppResult.fail(auth.failure());
        }
        String currentVersion = guideVersionRegistry.current()
                .map(GuideVersion::version)
                .orElse(null);
        List<GuideVersionView> versions = guideVersionRegistry.available().stream()
                .map(version -> new GuideVersionView(
                        version.version(),
                        version.importedAt(),
                        version.operatorId(),
                        version.scope(),
                        version.version().equals(currentVersion)))
                .toList();
        return AppResult.ok(new GuideListResult(versions, currentVersion));
    }

    /**
     * 当前生效指南版本。登录页需要在登录前展示，故不要求 Authorization；
     * 只暴露版本号、展示名、导入时间、适用范围，不包含指南内容。
     */
    @Transactional(readOnly = true)
    public AppResult<GuideCurrentView> currentGuide() {
        GuideCurrentView view = guideVersionRegistry.current()
                .map(version -> new GuideCurrentView(
                        version.version(),
                        GuideVersionRegistry.displayName(version),
                        version.importedAt(),
                        version.scope(),
                        version.status(),
                        true))
                .orElse(null);
        return AppResult.ok(view);
    }

    private static Set<IdentityType> queryableIdentities(IdentityType callerIdentity) {
        if (callerIdentity == null) {
            return Set.of();
        }
        return switch (callerIdentity) {
            case ADMIN -> ALL_PEOPLE;
            case TEACHING_ADMIN -> TEACHING_PEOPLE;
            case TASK_MANAGER -> ANNOTATION_PEOPLE;
            // 仲裁员只用于选择领域专家，避免借该接口枚举其他人员。
            case ARBITER -> Set.of(IdentityType.EXPERT);
            default -> Set.of();
        };
    }

    private Auth authenticate(String credential) {
        LoginUser user = sessionRepository.findByCredential(credential).orElse(null);
        if (user == null) {
            return new Auth(null, null, "登录已失效，请重新登录");
        }
        Account account = accountRepository.findById(user.accountId()).orElse(null);
        if (account == null) {
            return new Auth(user, null, "账号不存在");
        }
        if (!identityRule.isEnabled(account)) {
            return new Auth(user, account, "账号已停用，请联系管理员");
        }
        return new Auth(user, account, null);
    }

    private static IdentityType identityOf(Account account, IdentityType requested) {
        if (requested != null) {
            return requested;
        }
        if (account.roles() == null) {
            return null;
        }
        return account.roles().stream()
                .map(Role::code)
                .filter(Objects::nonNull)
                .map(PublicQueryAppService::parseIdentity)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private static IdentityType parseIdentity(String code) {
        try {
            return IdentityType.valueOf(code);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private record Auth(LoginUser user, Account account, String failure) {
    }
}
