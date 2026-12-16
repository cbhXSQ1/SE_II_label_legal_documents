package com.seii.legal.function.service;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.common.security.AccountPasswords;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.data.entity.ApprovalRecord;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.Unit;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.ApplicationRepository;
import com.seii.legal.data.repository.UnitRepository;
import com.seii.legal.function.dto.AdminDtos;
import com.seii.legal.function.dto.ApplicationStatusView;
import com.seii.legal.function.dto.GovernanceDtos;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.CredentialDeliveryCipher;
import com.seii.legal.function.support.FunctionHelpers;
import com.seii.legal.function.support.TimeFormats;
import com.seii.legal.function.support.UnitNameNormalizer;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 两级单位治理：总管理员（新单位审批、单位管理）与单位管理员（本单位申请审批、成员查看）。
 */
@Service
public class GovernanceService {

    private static final Set<IdentityType> ADMIN_ONLY = Set.of(IdentityType.ADMIN);
    private static final Set<IdentityType> UNIT_ADMIN_ONLY = Set.of(IdentityType.UNIT_ADMIN);
    private static final Set<IdentityType> FORBIDDEN_APPLY_IDENTITIES =
            Set.of(IdentityType.ADMIN, IdentityType.UNIT_ADMIN, IdentityType.TEACHING_ADMIN);

    private final AuthActionTemplate authTemplate;
    private final UnitRepository unitRepository;
    private final AccountRepository accountRepository;
    private final ApplicationRepository applicationRepository;
    private final CredentialDeliveryCipher credentialDeliveryCipher;

    public GovernanceService(AuthActionTemplate authTemplate,
                             UnitRepository unitRepository,
                             AccountRepository accountRepository,
                             ApplicationRepository applicationRepository,
                             CredentialDeliveryCipher credentialDeliveryCipher) {
        this.authTemplate = authTemplate;
        this.unitRepository = unitRepository;
        this.accountRepository = accountRepository;
        this.applicationRepository = applicationRepository;
        this.credentialDeliveryCipher = credentialDeliveryCipher;
    }

    @Transactional(readOnly = true)
    public AppResult<List<GovernanceDtos.PublicUnit>> publicUnits() {
        List<GovernanceDtos.PublicUnit> units = unitRepository.findActive().stream()
                .map(unit -> new GovernanceDtos.PublicUnit(unit.unitId(), unit.name()))
                .toList();
        return AppResult.ok(units);
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<GovernanceDtos.GovernanceApplicationItem>> listUnitApplications(
            String credential, String status, Integer page, Integer size) {
        return authTemplate.execute(credential, UNIT_ADMIN_ONLY, null, null, "仅单位管理员可查看本单位申请", ctx -> {
            String error = checkUnitAdmin(ctx.account());
            if (error != null) return AppResult.fail(error);
            int p = FunctionHelpers.normalizePage(page);
            int s = FunctionHelpers.normalizeSize(size);
            PageResult<AccountApplication> raw = applicationRepository.findGovernanceApplications(
                    AccountApplication.UNIT_MODE_EXISTING, ctx.account().unitId(),
                    parseApplicationStatus(status), p, s);
            List<GovernanceDtos.GovernanceApplicationItem> items = raw.records().stream()
                    .map(this::toApplicationItem).toList();
            return AppResult.ok(new PageResult<>(items, raw.total(), raw.page(), raw.size()));
        });
    }

    @Transactional
    public AppResult<GovernanceDtos.GovernanceReviewResponse> reviewUnitApplication(
            String credential, String applicationId, GovernanceDtos.ReviewUnitApplicationRequest request) {
        return authTemplate.execute(credential, UNIT_ADMIN_ONLY, null, null, "仅单位管理员可审批本单位申请", ctx -> {
            String error = checkUnitAdmin(ctx.account());
            if (error != null) return AppResult.fail(error);
            return reviewExistingApplication(ctx, applicationId, request);
        });
    }

    private AppResult<GovernanceDtos.GovernanceReviewResponse> reviewExistingApplication(
            AuthActionTemplate.AuthContext ctx, String applicationId,
            GovernanceDtos.ReviewUnitApplicationRequest request) {
        String action = request == null ? null : trimToNull(request.action());
        String note = request == null ? null : trimToNull(request.note());
        Boolean approve = parseDecision(action);
        if (approve == null) return AppResult.fail("请选择审批结果");
        if (applicationId == null || applicationId.isBlank()) return AppResult.fail("申请标识不能为空");
        if (!approve && note == null) return AppResult.fail("请填写拒绝原因");

        AccountApplication app = applicationRepository.findById(applicationId.trim())
                .orElseThrow(() -> new BusinessException("账号申请不存在"));
        if (app.status() != ApplicationStatus.PENDING) return AppResult.fail("这条申请已经审批");
        if (!AccountApplication.UNIT_MODE_EXISTING.equals(app.unitMode())
                || app.unitId() == null || !app.unitId().equals(ctx.account().unitId())) {
            return AppResult.fail("无权审批其他单位的账号申请");
        }
        Unit unit = unitRepository.findById(app.unitId())
                .orElseThrow(() -> new BusinessException("所属单位不存在"));
        if (!Unit.STATUS_ACTIVE.equals(unit.status())) return AppResult.fail("所属单位已停用，无法审批");

        String operatorId = ctx.user().accountId();
        LocalDateTime now = TimeFormats.now();
        String login = null;
        String accountId = null;
        ApplicationStatus nextStatus;
        String message;

        if (approve) {
            IdentityType identity = app.identity();
            if (identity == null || FORBIDDEN_APPLY_IDENTITIES.contains(identity)) {
                return AppResult.fail("申请身份无效，无法批准");
            }
            login = generateLogin();
            String temporaryPassword = AccountPasswords.temporaryPassword();
            List<Role> roles = List.of(new Role(identity.name(), identity.displayName(), identity.defaultSystem()));
            accountId = accountRepository.save(new Account(
                    null, login, temporaryPassword, app.name(), unit.name(), AccountStatus.ENABLED, roles,
                    unit.unitId(), Account.ORG_ROLE_MEMBER));
            String deliverySecret = credentialDeliveryCipher.encrypt(temporaryPassword);
            nextStatus = ApplicationStatus.APPROVED;
            message = "审批通过，系统已生成登录账号；申请人可在登录页「查询申请结果」中查看账号和初始密码。";
            applicationRepository.completeGovernanceReview(app.applicationId(), nextStatus, operatorId, now, note,
                    login, null, accountId, deliverySecret);
        } else {
            nextStatus = ApplicationStatus.REJECTED;
            message = "已拒绝该申请";
            applicationRepository.completeGovernanceReview(app.applicationId(), nextStatus, operatorId, now, note,
                    null, null, null, null);
        }
        applicationRepository.saveApproval(new ApprovalRecord(
                null, app.applicationId(), nextStatus.name(), operatorId, now, note));
        return AppResult.ok(new GovernanceDtos.GovernanceReviewResponse(
                app.applicationId(), nextStatus, login, unit.unitId(), unit.name(), message));
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<GovernanceDtos.GovernanceApplicationItem>> listNewUnitApplications(
            String credential, String status, Integer page, Integer size) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅总管理员可查看新单位申请", ctx -> {
            int p = FunctionHelpers.normalizePage(page);
            int s = FunctionHelpers.normalizeSize(size);
            PageResult<AccountApplication> raw = applicationRepository.findGovernanceApplications(
                    AccountApplication.UNIT_MODE_NEW, null, parseApplicationStatus(status), p, s);
            List<GovernanceDtos.GovernanceApplicationItem> items = raw.records().stream()
                    .map(this::toApplicationItem).toList();
            return AppResult.ok(new PageResult<>(items, raw.total(), raw.page(), raw.size()));
        });
    }

    @Transactional
    public AppResult<GovernanceDtos.GovernanceReviewResponse> reviewNewUnitApplication(
            String credential, String applicationId, GovernanceDtos.ReviewUnitApplicationRequest request) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅总管理员可审批新单位申请", ctx -> {
            String action = request == null ? null : trimToNull(request.action());
            String note = request == null ? null : trimToNull(request.note());
            Boolean approve = parseDecision(action);
            if (approve == null) return AppResult.fail("请选择审批结果");
            if (applicationId == null || applicationId.isBlank()) return AppResult.fail("申请标识不能为空");
            if (!approve && note == null) return AppResult.fail("请填写拒绝原因");

            AccountApplication app = applicationRepository.findById(applicationId.trim())
                    .orElseThrow(() -> new BusinessException("账号申请不存在"));
            if (app.status() != ApplicationStatus.PENDING) return AppResult.fail("这条申请已经审批");
            if (!AccountApplication.UNIT_MODE_NEW.equals(app.unitMode())) {
                return AppResult.fail("这条申请不是新单位申请");
            }

            String operatorId = ctx.user().accountId();
            LocalDateTime now = TimeFormats.now();
            if (!approve) {
                applicationRepository.completeGovernanceReview(app.applicationId(), ApplicationStatus.REJECTED,
                        operatorId, now, note, null, null, null, null);
                applicationRepository.saveApproval(new ApprovalRecord(
                        null, app.applicationId(), ApplicationStatus.REJECTED.name(), operatorId, now, note));
                return AppResult.ok(new GovernanceDtos.GovernanceReviewResponse(
                        app.applicationId(), ApplicationStatus.REJECTED, null, null, null, "已拒绝该新单位申请"));
            }

            String requestedUnitName = request != null && trimToNull(request.unitName()) != null
                    ? trimToNull(request.unitName())
                    : (trimToNull(app.requestedUnitName()) != null ? trimToNull(app.requestedUnitName()) : trimToNull(app.unit()));
            if (requestedUnitName == null) return AppResult.fail("请填写要创建的单位名称");
            if (requestedUnitName.length() > 100) return AppResult.fail("单位名称不能超过 100 个字符");
            String nameNorm = UnitNameNormalizer.normalize(requestedUnitName);
            if (nameNorm.isBlank()) return AppResult.fail("请填写要创建的单位名称");
            if (unitRepository.findByNameNorm(nameNorm).isPresent()) {
                return AppResult.fail("已存在同名单位，无法重复创建，请直接选择该单位申请或拒绝本申请");
            }
            IdentityType identity = app.identity();
            if (identity == null || FORBIDDEN_APPLY_IDENTITIES.contains(identity)) {
                return AppResult.fail("申请身份无效，无法批准");
            }

            long unitSeq = accountRepository.nextLoginSequence();
            String unitCode = String.format(Locale.ROOT, "UNIT-%08d", unitSeq);
            String newUnitId = unitRepository.save(new Unit(
                    null, requestedUnitName.trim(), nameNorm, unitCode, Unit.STATUS_ACTIVE,
                    null, app.applicationId(), now, now));
            if (newUnitId == null || newUnitId.isBlank()) {
                throw new BusinessException("单位创建失败");
            }

            String login = generateLogin();
            String temporaryPassword = AccountPasswords.temporaryPassword();
            List<Role> roles = List.of(
                    new Role(identity.name(), identity.displayName(), identity.defaultSystem()),
                    new Role(IdentityType.UNIT_ADMIN.name(), IdentityType.UNIT_ADMIN.displayName(), SystemType.ADMIN));
            String accountId = accountRepository.save(new Account(
                    null, login, temporaryPassword, app.name(), requestedUnitName.trim(), AccountStatus.ENABLED,
                    roles, newUnitId, Account.ORG_ROLE_UNIT_ADMIN));
            unitRepository.updateAdmin(newUnitId, accountId, now);
            String deliverySecret = credentialDeliveryCipher.encrypt(temporaryPassword);
            applicationRepository.completeGovernanceReview(app.applicationId(), ApplicationStatus.APPROVED,
                    operatorId, now, note, login, newUnitId, accountId, deliverySecret);
            applicationRepository.saveApproval(new ApprovalRecord(
                    null, app.applicationId(), ApplicationStatus.APPROVED.name(), operatorId, now, note));
            return AppResult.ok(new GovernanceDtos.GovernanceReviewResponse(
                    app.applicationId(), ApplicationStatus.APPROVED, login, newUnitId, requestedUnitName.trim(),
                    "已创建单位并任命首位申请人为单位管理员；申请人可在登录页「查询申请结果」中查看账号和初始密码。"));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<GovernanceDtos.UnitView>> listUnits(
            String credential, String keyword, String status, Integer page, Integer size) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅总管理员可查看单位列表", ctx -> {
            int p = FunctionHelpers.normalizePage(page);
            int s = FunctionHelpers.normalizeSize(size);
            PageResult<Unit> raw = unitRepository.search(keyword, trimToNull(status), p, s);
            List<GovernanceDtos.UnitView> items = raw.records().stream()
                    .map(this::toUnitView).toList();
            return AppResult.ok(new PageResult<>(items, raw.total(), raw.page(), raw.size()));
        });
    }

    @Transactional
    public AppResult<Void> updateUnitStatus(String credential, String unitId, String status) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅总管理员可管理单位", ctx -> {
            String normalized = trimToNull(status);
            if (normalized == null) return AppResult.fail("请选择单位状态");
            normalized = normalized.toUpperCase(Locale.ROOT);
            if (!Set.of(Unit.STATUS_ACTIVE, Unit.STATUS_SUSPENDED, Unit.STATUS_ARCHIVED).contains(normalized)) {
                return AppResult.fail("单位状态无效");
            }
            Unit unit = unitRepository.findById(unitId).orElse(null);
            if (unit == null) return AppResult.fail("单位不存在");
            unitRepository.updateStatus(unit.unitId(), normalized, TimeFormats.now());
            return AppResult.ok(null);
        });
    }

    @Transactional
    public AppResult<Void> transferUnitAdmin(String credential, String unitId,
                                              GovernanceDtos.TransferUnitAdminRequest request) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅总管理员可任命单位管理员", ctx -> {
            Unit unit = unitRepository.findById(unitId).orElse(null);
            if (unit == null) return AppResult.fail("单位不存在");
            String targetId = request == null ? null : trimToNull(request.accountId());
            String targetLogin = request == null ? null : trimToNull(request.accountLogin());
            Account target = null;
            if (targetId != null) target = accountRepository.findById(targetId).orElse(null);
            else if (targetLogin != null) target = accountRepository.findByAccount(targetLogin).orElse(null);
            if (target == null) return AppResult.fail("目标账号不存在");
            if (target.unitId() == null || !target.unitId().equals(unit.unitId())) {
                return AppResult.fail("目标账号不属于该单位");
            }
            if (target.status() != AccountStatus.ENABLED) return AppResult.fail("目标账号已停用");
            LocalDateTime now = TimeFormats.now();
            String operatorId = ctx.user().accountId();
            Account previous = unit.adminAccountId() == null ? null
                    : accountRepository.findById(unit.adminAccountId()).orElse(null);
            if (previous != null && !previous.accountId().equals(target.accountId())) {
                List<Role> previousRoles = new ArrayList<>(previous.roles() == null ? List.of() : previous.roles());
                previousRoles.removeIf(role -> IdentityType.UNIT_ADMIN.name().equalsIgnoreCase(role.code()));
                if (previousRoles.isEmpty()) return AppResult.fail("原单位管理员至少需要保留一个业务身份");
                accountRepository.saveRoles(previous.accountId(), previousRoles, operatorId, now);
                accountRepository.updateOrgRole(previous.accountId(), Account.ORG_ROLE_MEMBER, operatorId, now);
            }
            List<Role> targetRoles = new ArrayList<>(target.roles() == null ? List.of() : target.roles());
            boolean hasUnitAdmin = targetRoles.stream()
                    .anyMatch(role -> IdentityType.UNIT_ADMIN.name().equalsIgnoreCase(role.code()));
            if (!hasUnitAdmin) {
                targetRoles.add(new Role(IdentityType.UNIT_ADMIN.name(), IdentityType.UNIT_ADMIN.displayName(), SystemType.ADMIN));
                accountRepository.saveRoles(target.accountId(), targetRoles, operatorId, now);
            }
            accountRepository.updateOrgRole(target.accountId(), Account.ORG_ROLE_UNIT_ADMIN, operatorId, now);
            unitRepository.updateAdmin(unit.unitId(), target.accountId(), now);
            return AppResult.ok(null);
        });
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<GovernanceDtos.UnitMemberView>> listUnitMembers(
            String credential, String keyword, Integer page, Integer size) {
        return authTemplate.execute(credential, UNIT_ADMIN_ONLY, null, null, "仅单位管理员可查看本单位成员", ctx -> {
            String error = checkUnitAdmin(ctx.account());
            if (error != null) return AppResult.fail(error);
            int p = FunctionHelpers.normalizePage(page);
            int s = FunctionHelpers.normalizeSize(size);
            PageResult<Account> raw = accountRepository.searchByUnit(
                    ctx.account().unitId(), keyword, null, p, s);
            List<GovernanceDtos.UnitMemberView> items = raw.records().stream()
                    .map(account -> new GovernanceDtos.UnitMemberView(
                            account.accountId(), account.account(), account.name(), account.unit(),
                            account.roles() == null ? List.of() : account.roles().stream().map(Role::code).toList(),
                            account.status(), account.orgRole()))
                    .toList();
            return AppResult.ok(new PageResult<>(items, raw.total(), raw.page(), raw.size()));
        });
    }

    /** 供匿名“查询申请结果”校验后获取展示信息与初始密码。 */
    @Transactional(readOnly = true)
    public ApplicationStatusView verifiedApplicationView(AccountApplication app) {
        String unitName = app.unit();
        if (app.createdUnitId() != null && !app.createdUnitId().isBlank()) {
            unitName = unitRepository.findById(app.createdUnitId()).map(Unit::name).orElse(unitName);
        }
        String initialPassword = null;
        if (app.status() == ApplicationStatus.APPROVED && app.deliverySecret() != null
                && !app.deliverySecret().isBlank()) {
            initialPassword = credentialDeliveryCipher.decrypt(app.deliverySecret());
        }
        return ApplicationStatusView.of(app, unitName, true, initialPassword);
    }

    private GovernanceDtos.GovernanceApplicationItem toApplicationItem(AccountApplication app) {
        List<AdminDtos.ApprovalView> approvals = applicationRepository.findApprovals(app.applicationId()).stream()
                .map(record -> new AdminDtos.ApprovalView(
                        record.action(),
                        accountRepository.findById(record.operatorId()).map(Account::name).orElse(record.operatorId()),
                        TimeFormats.format(record.time()),
                        record.note()))
                .toList();
        Unit createdUnit = app.createdUnitId() == null ? null : unitRepository.findById(app.createdUnitId()).orElse(null);
        return new GovernanceDtos.GovernanceApplicationItem(
                app.applicationId(), app.name(), app.unitMode(), app.unitId(), app.unit(),
                app.requestedUnitName(),
                app.system(), app.system() == null ? null : app.system().displayName(),
                app.identity(), app.identity() == null ? null : app.identity().displayName(),
                app.studentNo(), app.teacherNo(), app.note(), app.status(),
                TimeFormats.format(app.appliedAt()), app.account(),
                app.createdUnitId(), createdUnit == null ? null : createdUnit.name(), app.createdAccountId(),
                app.approverId() == null ? null
                        : accountRepository.findById(app.approverId()).map(Account::name).orElse(app.approverId()),
                TimeFormats.format(app.approvedAt()), approvals);
    }

    private GovernanceDtos.UnitView toUnitView(Unit unit) {
        Account admin = unit.adminAccountId() == null ? null
                : accountRepository.findById(unit.adminAccountId()).orElse(null);
        return new GovernanceDtos.UnitView(
                unit.unitId(), unit.name(), unit.code(), unit.status(),
                unit.adminAccountId(),
                admin == null ? null : admin.name(),
                admin == null ? null : admin.account(),
                accountRepository.countByUnitId(unit.unitId()),
                TimeFormats.format(unit.createdAt()));
    }

    private String checkUnitAdmin(Account account) {
        if (account == null) return "账号不存在";
        if (!Account.ORG_ROLE_UNIT_ADMIN.equals(account.orgRole())) {
            return "当前账号不是单位管理员，请使用单位管理员账号登录";
        }
        if (account.unitId() == null || account.unitId().isBlank()) return "当前账号未绑定单位";
        Unit unit = unitRepository.findById(account.unitId()).orElse(null);
        if (unit == null) return "所属单位不存在";
        if (!account.accountId().equals(unit.adminAccountId())) return "当前账号不是该单位的现任管理员";
        if (!Unit.STATUS_ACTIVE.equals(unit.status())) return "所属单位已停用";
        return null;
    }

    private String generateLogin() {
        for (int attempt = 0; attempt < 8; attempt++) {
            long seq = accountRepository.nextLoginSequence();
            String candidate = String.format(Locale.ROOT, "U%010d", seq);
            if (accountRepository.findByAccount(candidate).isEmpty()) return candidate;
        }
        throw new BusinessException("登录账号生成失败，请稍后重试");
    }

    private static Boolean parseDecision(String action) {
        if (action == null) return null;
        String normalized = action.trim().toUpperCase(Locale.ROOT);
        if ("APPROVE".equals(normalized) || "APPROVED".equals(normalized)) return Boolean.TRUE;
        if ("REJECT".equals(normalized) || "REJECTED".equals(normalized)) return Boolean.FALSE;
        return null;
    }

    private static ApplicationStatus parseApplicationStatus(String status) {
        if (status == null || status.isBlank()) return ApplicationStatus.PENDING;
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(normalized)) return null;
        try {
            return ApplicationStatus.valueOf(normalized);
        } catch (IllegalArgumentException exception) {
            return ApplicationStatus.PENDING;
        }
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
