package com.seii.legal.function.service;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.common.security.AccountPasswords;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.data.entity.AccountChangeLog;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.ApprovalRecord;
import com.seii.legal.data.entity.GuideDiagramRules;
import com.seii.legal.data.entity.GuideEdgeRule;
import com.seii.legal.data.entity.GuideNodeRule;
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
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.function.dto.AdminDtos;
import com.seii.legal.function.dto.teachingadmin.ProvisionedAccountResult;
import com.seii.legal.function.event.DomainNotificationEvent;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.ConflictStatsProvider;
import com.seii.legal.function.support.FunctionHelpers;
import com.seii.legal.function.support.GuideVersionRegistry;
import com.seii.legal.function.support.TimeFormats;
import com.seii.legal.rule.guide.GuideRule;
import com.seii.legal.rule.identity.AccountRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理员端用例编排（ADMIN-01…07）。
 */
@Service
public class AdminAppService {

    private static final Set<IdentityType> ADMIN_ONLY = Set.of(IdentityType.ADMIN);

    private final AuthActionTemplate authTemplate;
    private final ApplicationRepository applicationRepository;
    private final AccountRepository accountRepository;
    private final GuideRepository guideRepository;
    private final GuideVersionRegistry guideVersionRegistry;
    private final FileRepository fileRepository;
    private final TaskRepository taskRepository;
    private final AnnotationRepository annotationRepository;
    private final TeachingAdminRepository teachingAdminRepository;
    private final AccountRule accountRule;
    private final GuideRule guideRule;
    private final ApplicationEventPublisher eventPublisher;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ConflictStatsProvider conflictStatsProvider;

    public AdminAppService(
            AuthActionTemplate authTemplate,
            ApplicationRepository applicationRepository,
            AccountRepository accountRepository,
            GuideRepository guideRepository,
            GuideVersionRegistry guideVersionRegistry,
            FileRepository fileRepository,
            TaskRepository taskRepository,
            AnnotationRepository annotationRepository,
            TeachingAdminRepository teachingAdminRepository,
            AccountRule accountRule,
            GuideRule guideRule,
            ApplicationEventPublisher eventPublisher) {
        this.authTemplate = authTemplate;
        this.applicationRepository = applicationRepository;
        this.accountRepository = accountRepository;
        this.guideRepository = guideRepository;
        this.guideVersionRegistry = guideVersionRegistry;
        this.fileRepository = fileRepository;
        this.taskRepository = taskRepository;
        this.annotationRepository = annotationRepository;
        this.teachingAdminRepository = teachingAdminRepository;
        this.accountRule = accountRule;
        this.guideRule = guideRule;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<AdminDtos.ApplicationItem>> listApplications(
            String credential, String status, Integer page, Integer size) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅管理员可查看账号申请", ctx -> {
            int p = FunctionHelpers.normalizePage(page);
            int s = FunctionHelpers.normalizeSize(size);
            ApplicationStatus statusFilter = parseApplicationStatus(status);
            PageResult<AccountApplication> raw = applicationRepository.findApplications(
                    IdentityType.ADMIN, null, statusFilter, p, s);
            List<AdminDtos.ApplicationItem> items = raw.records().stream()
                    .map(this::toApplicationItem)
                    .toList();
            return AppResult.ok(new PageResult<>(items, raw.total(), raw.page(), raw.size()));
        });
    }

    @Transactional
    public AppResult<ProvisionedAccountResult> reviewApplication(
            String credential, AdminDtos.ReviewApplicationRequest request) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅管理员可审批账号申请", ctx -> {
            if (request == null || request.applicationId() == null || request.applicationId().isBlank()) {
                return AppResult.fail("申请标识不能为空");
            }
            if (request.action() == null) {
                return AppResult.fail("请选择审批动作");
            }
            AccountApplication app = applicationRepository.findById(request.applicationId())
                    .orElseThrow(() -> new BusinessException("账号申请不存在"));
            if (app.status() != ApplicationStatus.PENDING) {
                return AppResult.fail("这条申请已经审批");
            }
            ApplicationStatus nextStatus = accountRule.nextApplicationStatus(app.status(), request.action());
            if (nextStatus == null) {
                return AppResult.fail("这条申请已经审批");
            }
            LocalDateTime now = TimeFormats.now();
            String reviewNote = trimToNull(request.note());
            if (nextStatus == ApplicationStatus.RETURNED && reviewNote == null) {
                return AppResult.fail("请填写退回补充原因");
            }
            String receiverId = null;
            ProvisionedAccountResult provisioned = null;

            if (nextStatus == ApplicationStatus.APPROVED) {
                List<IdentityType> granted = (request.roles() != null && !request.roles().isEmpty())
                        ? request.roles()
                        : (app.identity() == null ? null : List.of(app.identity()));
                if (granted == null) {
                    return AppResult.fail("申请缺少身份信息，无法批准");
                }
                String roleError = accountRule.checkRoleCombination(granted);
                if (roleError != null) {
                    return AppResult.fail(roleError);
                }
                if (app.system() != null) {
                    boolean mismatched = granted.stream().anyMatch(role -> role == null || !role.belongsTo(app.system()));
                    if (mismatched) {
                        return AppResult.fail("所选身份不属于申请的系统");
                    }
                }
                // FR-ACC：教师/学生账号由教学系统管理员审批，系统管理员不能越权建号。
                boolean teachingRole = granted.stream()
                        .anyMatch(role -> role == IdentityType.TEACHER || role == IdentityType.STUDENT);
                if (teachingRole) {
                    return AppResult.fail("教师/学生账号由教学系统管理员审批");
                }
                String loginCode = resolveAccountLogin(app);
                if (loginCode == null) {
                    return AppResult.fail("申请缺少登录账号，无法批准");
                }
                if (accountRepository.findByAccount(loginCode).isPresent()) {
                    return AppResult.fail("账号已经存在，无法批准该申请");
                }
                List<Role> roleEntities = granted.stream()
                        .map(r -> new Role(r.name(), FunctionHelpers.identityName(r), FunctionHelpers.defaultSystem(r)))
                        .toList();
                String temporaryPassword = AccountPasswords.temporaryPassword();
                String newAccountId = accountRepository.save(new Account(
                        null, loginCode, temporaryPassword, app.name(), app.unit(), AccountStatus.ENABLED, roleEntities));
                accountRepository.saveRoles(newAccountId, roleEntities, ctx.user().accountId(), now);
                receiverId = newAccountId;
                provisioned = new ProvisionedAccountResult(
                        newAccountId, loginCode, temporaryPassword, true);
            } else {
                receiverId = accountRepository.findByAccount(app.account())
                        .map(Account::accountId)
                        .orElse(null);
            }

            applicationRepository.updateStatus(app.applicationId(), nextStatus, ctx.user().accountId(), now, reviewNote);
            applicationRepository.saveApproval(new ApprovalRecord(
                    null, app.applicationId(), nextStatus.name(), ctx.user().accountId(), now, reviewNote));

            if (receiverId != null) {
                eventPublisher.publishEvent(new DomainNotificationEvent(
                        List.of(receiverId),
                        "APPROVAL_RESULT",
                        "账号申请审批结果通知",
                        "您的账号申请处理结果：" + applicationStatusText(nextStatus)
                                + (reviewNote == null ? "" : "，说明：" + reviewNote),
                        true
                ));
            }
            return AppResult.ok(provisioned, List.of("查看待审批申请"));
        });
    }

    private AdminDtos.ApplicationItem toApplicationItem(AccountApplication application) {
        List<AdminDtos.ApprovalView> approvals = applicationRepository
                .findApprovals(application.applicationId()).stream()
                .map(record -> new AdminDtos.ApprovalView(
                        record.action(),
                        accountRepository.findById(record.operatorId())
                                .map(Account::name).orElse(record.operatorId()),
                        TimeFormats.format(record.time()),
                        record.note()))
                .toList();
        return new AdminDtos.ApplicationItem(
                application.applicationId(), application.account(), application.name(),
                application.unit(), application.system(), application.identity(),
                application.identity() == IdentityType.STUDENT ? application.account() : null,
                application.identity() == IdentityType.TEACHER ? application.account() : null,
                application.note(), TimeFormats.format(application.appliedAt()),
                application.status(), approvals);
    }

    private static ApplicationStatus parseApplicationStatus(String status) {
        if (status == null || status.isBlank()) {
            return ApplicationStatus.PENDING;
        }
        if ("ALL".equalsIgnoreCase(status.trim())) {
            return null;
        }
        try {
            return ApplicationStatus.valueOf(status.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return ApplicationStatus.PENDING;
        }
    }

    private static String applicationStatusLabel(ApplicationStatus status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case PENDING -> "待审批";
            case APPROVED -> "已通过";
            case RETURNED -> "已退回补充";
            case REJECTED -> "已拒绝";
        };
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<AdminDtos.AccountItem>> listAccounts(
            String credential, String keyword, String status, Integer page, Integer size) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅管理员可查看账号列表", ctx -> {
            int p = FunctionHelpers.normalizePage(page);
            int s = FunctionHelpers.normalizeSize(size);
            PageResult<Account> raw = accountRepository.search(keyword, parseAccountStatus(status), p, s);
            List<AdminDtos.AccountItem> items = raw.records().stream()
                    .map(a -> new AdminDtos.AccountItem(
                            a.accountId(),
                            a.account(),
                            a.name(),
                            a.unit(),
                            a.roles() == null ? List.of() : a.roles().stream().map(Role::code).toList(),
                            a.status()
                    ))
                    .toList();
            return AppResult.ok(new PageResult<>(items, raw.total(), raw.page(), raw.size()));
        });
    }

    private static AccountStatus parseAccountStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return AccountStatus.valueOf(status.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    @Transactional
    public AppResult<Void> updateAccountRoles(String credential, AdminDtos.UpdateAccountRolesRequest request) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅管理员可修改账号角色与状态", ctx -> {
            if (request == null || request.accountId() == null || request.accountId().isBlank()) {
                return AppResult.fail("账号标识不能为空");
            }
            if (!accountRule.canModifyOtherRole(ctx.user().accountId(), request.accountId())) {
                return AppResult.fail("自己的角色由其他管理员修改");
            }
            if (request.roles() != null) {
                String roleError = accountRule.checkRoleCombination(request.roles());
                if (roleError != null) {
                    return AppResult.fail(roleError);
                }
            }
            Account target = accountRepository.findById(request.accountId())
                    .orElseThrow(() -> new BusinessException("账号不存在"));
            List<Role> beforeRoles = target.roles() == null ? List.of() : target.roles();
            List<Role> afterRoles = (request.roles() == null)
                    ? beforeRoles
                    : request.roles().stream()
                    .map(r -> new Role(r.name(), FunctionHelpers.identityName(r), FunctionHelpers.defaultSystem(r)))
                    .toList();
            if (afterRoles.isEmpty() || !accountRule.atLeastOneRole(afterRoles, null)) {
                return AppResult.fail("账号至少要有一个角色");
            }
            AccountStatus afterStatus = request.status() == null ? target.status() : request.status();
            LocalDateTime now = TimeFormats.now();

            accountRepository.saveRoles(target.accountId(), afterRoles, ctx.user().accountId(), now);
            // 移除学生身份时同步清理班级成员关系，避免账号与班级不一致。
            if (hasRole(beforeRoles, IdentityType.STUDENT) && !hasRole(afterRoles, IdentityType.STUDENT)) {
                teachingAdminRepository.removeClassMember(target.accountId(), now);
            }
            if (afterStatus != target.status()) {
                accountRepository.updateStatus(target.accountId(), afterStatus, ctx.user().accountId(), now);
            }
            accountRepository.saveChangeLog(new AccountChangeLog(
                    target.accountId(), beforeRoles, afterRoles, target.status(), afterStatus,
                    ctx.user().accountId(), now));
            return AppResult.ok(null);
        });
    }

    @Transactional
    public AppResult<AdminDtos.ImportGuideResponse> importGuide(
            String credential, AdminDtos.ImportGuideRequest request) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅管理员可导入指南", ctx -> {
            if (request == null || request.version() == null || request.version().isBlank()) {
                return AppResult.fail("版本号不能为空");
            }
            if (request.scope() == null || request.scope().isBlank()) {
                return AppResult.fail("适用范围不能为空");
            }
            List<GuideVersion> existing = guideRepository.findAll();
            if (!guideRule.canSaveVersion(request.version(), existing)) {
                return AppResult.fail("版本号已存在");
            }

            List<GuideTypeItem> nonProps;
            List<GuideTypeItem> props;
            List<GuideRelationItem> relations;
            GuideDiagramRules diagramRules;
            List<String> parseWarnings = List.of();
            if (request.content() != null) {
                nonProps = safeList(request.content().nonProps());
                props = safeList(request.content().props());
                relations = safeList(request.content().relations());
                diagramRules = request.content().diagramRules();
            } else if (request.fileId() != null && !request.fileId().isBlank()) {
                StoredFile file = fileRepository.find(request.fileId())
                        .orElseThrow(() -> new BusinessException("指南文件不存在"));
                GuideRule.GuideParseResult parsed =
                        guideRule.parseLabels(file.content(), file.format());
                if (parsed.hasErrors()) {
                    return AppResult.fail("指南文件解析未通过：" + String.join("；", parsed.errors()));
                }
                nonProps = safeList(parsed.content().nonPropositionTypes());
                props = safeList(parsed.content().propositionTypes());
                relations = safeList(parsed.content().relationTypes());
                diagramRules = parsed.content().diagramRules();
                parseWarnings = safeList(parsed.warnings());
            } else {
                return AppResult.fail("请上传指南文件或提供解析后的标签内容");
            }
            // 保存绝不能悄悄用内置默认标签补齐：缺任何一类都要求管理员显式补全。
            List<String> contentErrors = contentErrors(nonProps, props, relations);
            if (!contentErrors.isEmpty()) {
                return AppResult.fail(String.join("；", contentErrors));
            }
            GuideDiagramRules normalizedRules = normalizeDiagramRules(diagramRules, props, relations);

            GuideVersion version = new GuideVersion(
                    request.version().trim(),
                    request.scope().trim(),
                    TimeFormats.now(),
                    ctx.user().accountId(),
                    GuideVersionRegistry.STATUS_ACTIVE,
                    nonProps,
                    props,
                    relations,
                    normalizedRules,
                    request.fileId()
            );
            guideRule.ensureReadOnly(version);
            // 新导入版本默认成为当前版本：先把旧 ACTIVE 降为 AVAILABLE，保持“单当前版本”不变量。
            guideRepository.updateStatuses(GuideVersionRegistry.STATUS_ACTIVE,
                    GuideVersionRegistry.STATUS_AVAILABLE);
            String savedVersion = guideRepository.saveVersion(version);
            return AppResult.ok(new AdminDtos.ImportGuideResponse(savedVersion, parseWarnings),
                    List.of("查看指南版本列表"));
        });
    }

    /** 三类标签缺一不可，且代码不能重复；返回可读的错误列表。 */
    private static List<String> contentErrors(
            List<GuideTypeItem> nonProps, List<GuideTypeItem> props, List<GuideRelationItem> relations) {
        List<String> errors = new ArrayList<>();
        if (nonProps.isEmpty() && props.isEmpty() && relations.isEmpty()) {
            errors.add("没有可保存的指南标签，请先解析文件或手工填写");
            return errors;
        }
        if (nonProps.isEmpty()) {
            errors.add("指南缺少非命题要素");
        }
        if (props.isEmpty()) {
            errors.add("指南缺少命题要素");
        }
        if (relations.isEmpty()) {
            errors.add("指南缺少关系类型");
        }
        if (!uniqueCodes(props) || !uniqueCodes(nonProps) || !uniqueRelationCodes(relations)) {
            errors.add("指南标签代码不能重复");
        }
        return errors;
    }

    @Transactional(readOnly = true)
    public AppResult<AdminDtos.GuideParseResponse> parseGuide(
            String credential, AdminDtos.GuideParseRequest request) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅管理员可解析指南", ctx -> {
            if (request == null || request.fileId() == null || request.fileId().isBlank()) {
                return AppResult.fail("指南文件不能为空");
            }
            StoredFile file = fileRepository.find(request.fileId())
                    .orElseThrow(() -> new BusinessException("指南文件不存在"));
            GuideRule.GuideParseResult parsed = guideRule.parseLabels(file.content(), file.format());
            List<GuideTypeItem> nonProps = safeList(parsed.content().nonPropositionTypes());
            List<GuideTypeItem> props = safeList(parsed.content().propositionTypes());
            List<GuideRelationItem> relations = safeList(parsed.content().relationTypes());
            GuideDiagramRules diagramRules = parsed.content().diagramRules() == null
                    ? new GuideDiagramRules(Map.of(), Map.of(), List.of())
                    : parsed.content().diagramRules();
            AdminDtos.GuideContentPayload content = new AdminDtos.GuideContentPayload(
                    nonProps, props, relations, diagramRules);
            return AppResult.ok(new AdminDtos.GuideParseResponse(
                    file.fileId(), file.fileName(), file.format(),
                    nonProps, props, relations, diagramRules, content,
                    parsed.parsedCount(),
                    safeList(parsed.warnings()),
                    safeList(parsed.errors()),
                    parsed.canSave()));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<AdminDtos.GuideDetailResponse> guideDetail(
            String credential, String version) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅管理员可查看指南版本", ctx -> {
            GuideVersion guide = guideVersionRegistry.find(version).orElse(null);
            if (guide == null) {
                return AppResult.fail("指南版本不存在");
            }
            String fileName = guide.fileId() == null ? null
                    : fileRepository.find(guide.fileId()).map(StoredFile::fileName).orElse(null);
            return AppResult.ok(new AdminDtos.GuideDetailResponse(
                    guide.version(),
                    guide.scope(),
                    TimeFormats.format(guide.importedAt()),
                    resolveUserName(guide.operatorId()),
                    guide.status(),
                    guide.fileId(),
                    fileName,
                    guide.nonPropositionTypes(),
                    guide.propositionTypes(),
                    guide.relationTypes(),
                    guide.diagramRules()
            ));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<AdminDtos.GuideListResponse> listGuides(String credential) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅管理员可查看指南版本管理", ctx -> {
            List<GuideVersion> list = guideVersionRegistry.all();
            String currentVersion = guideVersionRegistry.current()
                    .map(GuideVersion::version)
                    .orElse(null);
            List<AdminDtos.GuideVersionItem> items = list.stream()
                    .map(g -> new AdminDtos.GuideVersionItem(
                            g.version(),
                            TimeFormats.format(g.importedAt()),
                            resolveUserName(g.operatorId()),
                            g.scope(),
                            g.status(),
                            g.version().equals(currentVersion),
                            g.nonPropositionTypes() == null ? 0 : g.nonPropositionTypes().size(),
                            g.propositionTypes() == null ? 0 : g.propositionTypes().size(),
                            g.relationTypes() == null ? 0 : g.relationTypes().size()
                    ))
                    .toList();
            return AppResult.ok(new AdminDtos.GuideListResponse(items, currentVersion, currentVersion));
        });
    }

    @Transactional
    public AppResult<Void> setCurrentGuide(String credential, String version) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "只有管理员可以切换当前指南版本", ctx -> {
            GuideVersion target = guideVersionRegistry.find(version).orElse(null);
            if (target == null) {
                return AppResult.fail("指南版本不存在");
            }
            if (guideVersionRegistry.isCurrent(target.version())) {
                return AppResult.ok(null, java.util.List.of("查看指南版本列表"));
            }
            // 当前版本 = 最新一个 ACTIVE；先把旧 ACTIVE 降为 AVAILABLE，再提升目标版本。
            guideRepository.updateStatuses(GuideVersionRegistry.STATUS_ACTIVE,
                    GuideVersionRegistry.STATUS_AVAILABLE);
            guideRepository.updateStatus(target.version(), GuideVersionRegistry.STATUS_ACTIVE);
            return AppResult.ok(null, java.util.List.of("查看指南版本列表"));
        });
    }

    @Transactional
    public AppResult<Void> archiveGuide(String credential, String version) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "只有管理员可以归档指南版本", ctx -> {
            GuideVersion target = guideVersionRegistry.find(version).orElse(null);
            if (target == null) {
                return AppResult.fail("指南版本不存在");
            }
            if (guideVersionRegistry.isCurrent(target.version())) {
                return AppResult.fail("当前生效版本不能直接归档，请先切换当前版本");
            }
            if (GuideVersionRegistry.isArchived(target)) {
                return AppResult.ok(null, java.util.List.of("查看指南版本列表"));
            }
            guideRepository.updateStatus(target.version(), GuideVersionRegistry.STATUS_ARCHIVED);
            return AppResult.ok(null, java.util.List.of("查看指南版本列表"));
        });
    }

    @Transactional
    public AppResult<Void> restoreGuide(String credential, String version) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "只有管理员可以恢复指南版本", ctx -> {
            GuideVersion target = guideVersionRegistry.find(version).orElse(null);
            if (target == null) {
                return AppResult.fail("指南版本不存在");
            }
            if (!GuideVersionRegistry.isArchived(target)) {
                return AppResult.fail("只有已归档版本可以恢复");
            }
            guideRepository.updateStatus(target.version(), GuideVersionRegistry.STATUS_AVAILABLE);
            return AppResult.ok(null, java.util.List.of("查看指南版本列表"));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<AdminDtos.OverviewResponse> overview(
            String credential, SystemType system, Integer page, Integer size) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null, "仅管理员可查看总体情况", ctx -> {
            int p = FunctionHelpers.normalizePage(page);
            int s = FunctionHelpers.normalizeSize(size);
            List<AdminDtos.OverviewTaskItem> allItems = new ArrayList<>();
            long totalConflicts = 0L;
            long totalPendingConflicts = 0L;
            long totalTasks = 0L;
            int fetchPage = 1;
            while (true) {
                PageResult<AnnotationTask> chunk =
                        taskRepository.findAll(system, fetchPage, PageResult.MAX_SIZE);
                totalTasks = chunk.total();
                for (AnnotationTask task : chunk.records()) {
                    TaskProgress progress = taskRepository.findProgress(task.taskId());
                    int due = progress != null ? progress.expectedCount()
                            : (task.annotatorIds() == null ? 0 : task.annotatorIds().size());
                    int submitted = progress != null ? progress.submittedCount() : 0;
                    int unsubmitted = progress != null ? progress.unsubmittedCount() : Math.max(0, due - submitted);
                    int conflictCount = progress != null ? progress.conflictCount() : 0;
                    int confirmedCount = progress != null ? progress.confirmedCount() : 0;
                    Double avgScore = progress != null ? progress.averageScore() : null;
                    int pendingConflicts = Math.max(0, pendingConflictCount(task) - conflictCount);
                    if (conflictStatsProvider != null) {
                        int decided = 0;
                        int pending = 0;
                        for (String documentId : task.documentIds() == null ? List.<String>of() : task.documentIds()) {
                            ConflictStatsProvider.ConflictStats stats =
                                    conflictStatsProvider.documentStats(task, documentId);
                            decided += stats.decided();
                            pending += stats.pending();
                        }
                        conflictCount = decided + pending;
                        pendingConflicts = pending;
                    }
                    totalConflicts += conflictCount;
                    totalPendingConflicts += pendingConflicts;
                    allItems.add(new AdminDtos.OverviewTaskItem(
                            task.taskId(),
                            task.name(),
                            resolveUserName(task.publisherId()),
                            TimeFormats.format(task.publishedAt()),
                            TimeFormats.format(task.deadline()),
                            due,
                            submitted,
                            unsubmitted,
                            conflictCount,
                            confirmedCount,
                            avgScore,
                            pendingConflicts
                    ));
                }
                boolean last = chunk.records().isEmpty()
                        || (long) fetchPage * PageResult.MAX_SIZE >= chunk.total();
                if (last) {
                    break;
                }
                fetchPage++;
            }
            int from = Math.min((p - 1) * s, allItems.size());
            int to = Math.min(from + s, allItems.size());
            List<AdminDtos.OverviewTaskItem> pageItems = from >= to
                    ? List.of() : List.copyOf(allItems.subList(from, to));
            return AppResult.ok(new AdminDtos.OverviewResponse(totalTasks, totalConflicts, pageItems,
                    totalPendingConflicts));
        });
    }

    private int pendingConflictCount(AnnotationTask task) {
        Map<String, Set<String>> contentsByRound = new LinkedHashMap<>();
        for (String documentId : task.documentIds() == null ? List.<String>of() : task.documentIds()) {
            TaskRound round = latestRound(task.taskId(), documentId);
            if (round == null) {
                continue;
            }
            Map<String, Submission> latest = new LinkedHashMap<>();
            for (Submission submission : annotationRepository.findSubmissionsByRound(
                    round.roundId(), null)) {
                if (submission == null || submission.annotatorId() == null
                        || (submission.status() != SubmissionStatus.SUBMITTED
                        && submission.status() != SubmissionStatus.LOCKED)) {
                    continue;
                }
                latest.put(submission.annotatorId(), submission);
            }
            Set<String> contents = new LinkedHashSet<>();
            for (Submission submission : latest.values()) {
                contents.add(String.valueOf(submission.content()));
            }
            contentsByRound.put(round.roundId(), contents);
        }
        int conflicts = 0;
        for (Set<String> contents : contentsByRound.values()) {
            if (contents.size() > 1) {
                conflicts++;
            }
        }
        return conflicts;
    }

    private TaskRound latestRound(String taskId, String documentId) {
        TaskRound chosen = null;
        for (RoundType type : List.of(RoundType.STRUCTURED, RoundType.CUTTING)) {
            Optional<TaskRound> open = taskRepository.findCurrentRound(taskId, documentId, type);
            if (open.isPresent()) {
                chosen = open.get();
                break;
            }
        }
        if (chosen == null) {
            for (TaskRound round : taskRepository.findRounds(taskId, documentId)) {
                if (chosen == null || round.sequence() > chosen.sequence()) {
                    chosen = round;
                }
            }
        }
        return chosen;
    }

    private static boolean hasRole(List<Role> roles, IdentityType identity) {
        if (roles == null) {
            return false;
        }
        return roles.stream().anyMatch(role -> role != null && role.code() != null
                && identity.name().equalsIgnoreCase(role.code().trim()));
    }

    private String resolveAccountLogin(AccountApplication app) {
        if (app.account() != null && !app.account().isBlank()) {
            return app.account().trim();
        }
        return "u_" + UUID.randomUUID().toString().substring(0, 8);
    }

    private String resolveUserName(String accountId) {
        if (accountId == null || accountId.isBlank()) {
            return "";
        }
        return accountRepository.findById(accountId).map(Account::name).orElse(accountId);
    }

    private static String applicationStatusText(ApplicationStatus status) {
        if (status == null) {
            return "已处理";
        }
        return switch (status) {
            case APPROVED -> "已批准";
            case REJECTED -> "已拒绝";
            case RETURNED -> "已退回";
            case PENDING -> "待审批";
        };
    }

    private static boolean uniqueCodes(List<GuideTypeItem> items) {
        Set<String> seen = new java.util.HashSet<>();
        for (GuideTypeItem item : items) {
            if (item == null || item.code() == null || item.code().isBlank()) {
                return false;
            }
            if (!seen.add(item.code().trim())) {
                return false;
            }
        }
        return true;
    }

    private static boolean uniqueRelationCodes(List<GuideRelationItem> items) {
        Set<String> seen = new java.util.HashSet<>();
        for (GuideRelationItem item : items) {
            if (item == null || item.code() == null || item.code().isBlank()) {
                return false;
            }
            if (!seen.add(item.code().trim())) {
                return false;
            }
        }
        return true;
    }

    private static GuideDiagramRules normalizeDiagramRules(
            GuideDiagramRules rules, List<GuideTypeItem> props, List<GuideRelationItem> relations) {
        // 只根据传入的标签生成节点/连线规则，不再用内置指南字典补齐，避免把默认标签写进版本。
        Map<String, GuideNodeRule> nodes = new LinkedHashMap<>();
        for (GuideTypeItem item : props) {
            nodes.put(item.code(), new GuideNodeRule(
                    "rect", "light", "#409eff", item.name()));
        }
        Map<String, GuideEdgeRule> edges = new LinkedHashMap<>();
        for (GuideRelationItem item : relations) {
            edges.put(item.code(), new GuideEdgeRule(
                    item.lineStyle(), item.arrow(), item.color(),
                    "circle", "hollow", item.name()));
        }
        if (rules != null) {
            if (rules.nodes() != null) {
                rules.nodes().forEach((code, rule) -> {
                    if (code != null && rule != null) {
                        nodes.put(code, rule);
                    }
                });
            }
            if (rules.edges() != null) {
                rules.edges().forEach((code, rule) -> {
                    if (code != null && rule != null) {
                        edges.put(code, rule);
                    }
                });
            }
        }
        List<String> legend = rules == null || rules.legend() == null
                ? List.of() : List.copyOf(rules.legend());
        return new GuideDiagramRules(Map.copyOf(nodes), Map.copyOf(edges), legend);
    }

    private <T> List<T> safeList(List<T> input) {
        return input == null ? List.of() : input;
    }
}
