package com.seii.legal.function.service;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.common.security.AccountPasswords;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountApplication;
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
import com.seii.legal.function.dto.teachingadmin.ImportFailure;
import com.seii.legal.function.dto.teachingadmin.ImportPreviewResult;
import com.seii.legal.function.dto.teachingadmin.ImportPreviewRow;
import com.seii.legal.function.dto.teachingadmin.ImportResult;
import com.seii.legal.function.dto.teachingadmin.ImportResultView;
import com.seii.legal.function.dto.teachingadmin.ProvisionedAccountResult;
import com.seii.legal.function.dto.teachingadmin.ReviewCommand;
import com.seii.legal.function.dto.teachingadmin.ResetPasswordCommand;
import com.seii.legal.function.dto.teachingadmin.ResetPasswordResult;
import com.seii.legal.function.support.FunctionHelpers;
import com.seii.legal.function.support.ImportFormatException;
import com.seii.legal.function.support.TeachingImportTemplate;
import com.seii.legal.function.support.TimeFormats;
import com.seii.legal.function.support.XlsxSheetReader;
import com.seii.legal.rule.identity.AccountRule;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.notification.NotificationService;
import com.seii.legal.rule.teaching.TeachingAdminRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TeachingAdminAppService {

    private static final String IMPORT_FORBIDDEN = "只有教学管理员可以导入班级和学生名单";
    private static final String CLASS_FORBIDDEN = "只有教学管理员可以查看班级";
    private static final String ACCOUNT_FORBIDDEN = "只有教学管理员可以查看教学账号";
    private static final String REVIEW_FORBIDDEN = "只有教学管理员可以审批教学账号申请";
    private static final String SCOPE_FORBIDDEN = "当前身份不能查看教学账号";
    private static final String COLUMN_CLASS_NO = "班级编号";
    private static final String COLUMN_CLASS_NAME = "班级名称";
    private static final String COLUMN_TERM = "学期";
    private static final String COLUMN_TEACHER_NO = "负责教师工号";
    private static final String COLUMN_STUDENT_NO = "学生学号";
    private static final String COLUMN_STUDENT_NAME = "学生姓名";
    private static final List<String> REQUIRED_COLUMNS = List.of(
            COLUMN_CLASS_NO, COLUMN_CLASS_NAME, COLUMN_TERM, COLUMN_TEACHER_NO, COLUMN_STUDENT_NO,
            COLUMN_STUDENT_NAME);
    private static final Map<String, String> HEADER_ALIASES = headerAliases();

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final ApplicationRepository applicationRepository;
    private final TeachingAdminRepository teachingAdminRepository;
    private final FileRepository fileRepository;
    private final IdentityRule identityRule;
    private final AccountRule accountRule;
    private final TeachingAdminRule teachingAdminRule;
    private final NotificationService notificationService;

    public TeachingAdminAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            ApplicationRepository applicationRepository,
            TeachingAdminRepository teachingAdminRepository,
            FileRepository fileRepository,
            IdentityRule identityRule,
            AccountRule accountRule,
            TeachingAdminRule teachingAdminRule,
            NotificationService notificationService) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.applicationRepository = applicationRepository;
        this.teachingAdminRepository = teachingAdminRepository;
        this.fileRepository = fileRepository;
        this.identityRule = identityRule;
        this.accountRule = accountRule;
        this.teachingAdminRule = teachingAdminRule;
        this.notificationService = notificationService;
    }

    public byte[] importTemplate() {
        return TeachingImportTemplate.create();
    }

    @Transactional(readOnly = true)
    public AppResult<ImportPreviewResult> previewImport(String credential, ImportCommand command) {
        AuthOutcome auth = authorize(credential, IMPORT_FORBIDDEN, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        Optional<StoredFile> found = findImportFile(command);
        if (found.isEmpty()) {
            return AppResult.fail("导入文件不存在");
        }
        List<ParsedRow> rows;
        try {
            rows = parseRows(found.get());
        } catch (ImportFormatException exception) {
            return AppResult.fail(exception.getMessage());
        }
        if (rows.isEmpty()) {
            return AppResult.fail("导入文件没有数据行，请填写后再上传");
        }
        Analysis analysis = analyze(rows);
        Map<Integer, String> reasons = analysis.reasons();
        List<ImportPreviewRow> previewRows = rows.stream()
                .map(row -> new ImportPreviewRow(row.rowNo(), row.classNo(), row.className(), row.term(),
                        row.teacherNo(), row.studentNo(), row.name(), !reasons.containsKey(row.rowNo()),
                        reasons.get(row.rowNo())))
                .toList();
        return AppResult.ok(new ImportPreviewResult(analysis.classCodes().size(), analysis.validRows().size(),
                analysis.failures().size(), analysis.duplicateStudentNos(), analysis.missingRows(),
                analysis.unmatchedTeachers(), analysis.unmatchedTeacherRows(), previewRows), List.of("开始导入"));
    }

    @Transactional
    public AppResult<ImportResult> importClasses(String credential, ImportCommand command) {
        AuthOutcome auth = authorize(credential, IMPORT_FORBIDDEN, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        Optional<StoredFile> found = findImportFile(command);
        if (found.isEmpty()) {
            return AppResult.fail("导入文件不存在");
        }
        List<ParsedRow> rows;
        try {
            rows = parseRows(found.get());
        } catch (ImportFormatException exception) {
            return AppResult.fail(exception.getMessage());
        }
        if (rows.isEmpty()) {
            return AppResult.fail("导入文件没有数据行，请填写后再上传");
        }

        Analysis analysis = analyze(rows);
        LocalDateTime now = LocalDateTime.now();
        Set<String> importedClasses = new LinkedHashSet<>();
        List<ImportResult.CreatedStudentAccount> createdStudents = new ArrayList<>();
        int studentCount = 0;

        for (ParsedRow row : analysis.validRows()) {
            Optional<String> teacherId = matchTeacher(row.teacherNo());
            Optional<TeachingClass> existingClass = teachingAdminRepository.findClassByCode(row.classNo());
            teachingAdminRule.classAction(row.classNo(), existingClass.map(List::of).orElse(List.of()));
            String classId;
            if (existingClass.isPresent()) {
                TeachingClass existing = existingClass.get();
                classId = teachingAdminRepository.saveClass(new TeachingClass(existing.classId(), row.classNo(),
                        row.className(), teacherId.orElse(existing.teacherId()), row.term(), existing.createdAt()));
            } else {
                classId = teachingAdminRepository.saveClass(new TeachingClass(null, row.classNo(), row.className(),
                        teacherId.orElse(null), row.term(), now));
            }
            importedClasses.add(row.classNo());

            Optional<Account> existingAccount = teachingAdminRepository.findByStudentNo(row.studentNo());
            String studentId;
            if (existingAccount.isPresent()) {
                studentId = existingAccount.get().accountId();
            } else {
                StudentAccountResult created = teachingAdminRepository.createStudentAccount(
                        row.studentNo(), row.name(), classId);
                studentId = created.accountId();
                if (created.created() && created.initialPassword() != null) {
                    createdStudents.add(new ImportResult.CreatedStudentAccount(
                            row.studentNo(), row.name(), created.initialPassword()));
                }
            }

            List<ClassMember> members = teachingAdminRepository.findClassMembers(classId);
            teachingAdminRule.studentClass(studentId, classId, members);
            Optional<TeachingClass> currentClass = teachingAdminRepository.findClassByStudentId(studentId);
            if (currentClass.isPresent() && !currentClass.get().classId().equals(classId)) {
                teachingAdminRepository.transferClass(studentId, currentClass.get().classId(), classId, now);
            } else {
                teachingAdminRepository.saveClassMember(classId, studentId, row.studentNo(), now, "ACTIVE");
            }
            studentCount++;
        }

        ImportRecord record = new ImportRecord(null, auth.user().accountId(), now,
                importedClasses.size(), studentCount, analysis.failures(), command.fileId(), command.fileId());
        String importId = teachingAdminRepository.saveImportRecord(record);
        ImportResult result = new ImportResult(importId, importedClasses.size(), studentCount,
                analysis.duplicateStudentNos(), analysis.missingRows(), analysis.unmatchedTeachers(),
                List.copyOf(createdStudents));
        return AppResult.ok(result, List.of("查看导入结果"));
    }

    @Transactional(readOnly = true)
    public AppResult<ImportResultView> importResult(String credential, String importId) {
        AuthOutcome auth = authorize(credential, CLASS_FORBIDDEN, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        Optional<ImportRecord> record = teachingAdminRepository.findImportRecord(importId);
        if (record.isEmpty()) {
            return AppResult.fail("导入记录不存在");
        }
        List<ImportFailure> failedRows = record.get().failures() == null ? List.of()
                : record.get().failures().stream()
                .map(row -> new ImportFailure(row.rowNo(), row.errors() == null ? "" : String.join("；", row.errors())))
                .toList();
        String downloadUrl = record.get().resultFileId() == null
                ? null : "/app/file/" + record.get().resultFileId();
        return AppResult.ok(new ImportResultView(record.get().classCount(), record.get().studentCount(),
                failedRows, downloadUrl), List.of("查看班级"));
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<ClassView>> listClasses(String credential, ClassQuery query) {
        AuthOutcome auth = authorize(credential, CLASS_FORBIDDEN, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        int page = page(query == null ? null : query.page());
        int size = size(query == null ? null : query.size());
        String term = query == null ? null : query.term();
        String teacherId = query == null ? null : query.teacherId();
        PageResult<TeachingClass> source = teachingAdminRepository.findClasses(term, teacherId, page, size);
        List<ClassView> views = source.records().stream()
                .map(item -> new ClassView(item.classId(), item.classCode(), item.name(), item.term(),
                        teacherName(item.teacherId()),
                        teachingAdminRepository.findClassMembers(item.classId()).size()))
                .toList();
        return AppResult.ok(new PageResult<>(views, source.total(), source.page(), source.size()),
                List.of("查看班级账号"));
    }

    @Transactional(readOnly = true)
    public AppResult<ClassMembersView> classMembers(String credential, String classId) {
        AuthOutcome auth = authorize(credential, CLASS_FORBIDDEN, classId);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (classId == null || classId.isBlank()
                || teachingAdminRepository.findClass(classId).isEmpty()) {
            return AppResult.fail("班级不存在");
        }
        List<ClassMembersView.Member> members = teachingAdminRepository.findClassMembers(classId)
                .stream()
                .map(member -> {
                    Account account = accountRepository.findById(member.studentId()).orElse(null);
                    return new ClassMembersView.Member(
                            member.studentId(),
                            account == null ? member.studentNo() : account.account(),
                            member.studentNo(),
                            account == null ? member.studentId() : account.name(),
                            member.status(),
                            memberStatusLabel(member.status()),
                            TimeFormats.format(member.joinedAt()));
                })
                .toList();
        return AppResult.ok(new ClassMembersView(members, members.size()),
                List.of("查看班级账号"));
    }

    /** 班级成员状态：后端统一给出中文，页面不再按英文码猜。 */
    private String memberStatusLabel(String status) {
        if (status == null || status.isBlank()) {
            return "未知";
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "ACTIVE", "ENABLED", "在班" -> "在班";
            case "LEFT", "REMOVED", "QUIT", "退班" -> "已退班";
            case "DISABLED", "停用" -> "停用";
            default -> status.trim();
        };
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<AccountView>> listAccounts(String credential, AccountQuery query) {
        String classId = query == null ? null : query.classId();
        AuthOutcome auth = authorize(credential, ACCOUNT_FORBIDDEN, classId);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        int page = page(query == null ? null : query.page());
        int size = size(query == null ? null : query.size());
        String keyword = query == null ? null : query.keyword();
        String status = query == null ? null : query.status();
        AccountStatus statusFilter = parseStatus(status);
        PageResult<Account> source = accountRepository.searchTeaching(
                keyword, statusFilter, classId, page, size);
        List<AccountView> views = source.records().stream()
                .map(this::toAccountView)
                .toList();
        return AppResult.ok(new PageResult<>(views, source.total(), source.page(), source.size()),
                List.of("查看账号申请"));
    }

    /**
     * 重置学生密码，返回仅展示一次的临时密码。
     */
    @Transactional
    public AppResult<ResetPasswordResult> resetStudentPassword(
            String credential, ResetPasswordCommand command) {
        AuthOutcome auth = authorize(credential, ACCOUNT_FORBIDDEN, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (command == null || isBlank(command.accountId())) {
            return AppResult.fail("账号标识不能为空");
        }
        Account account = accountRepository.findById(command.accountId()).orElse(null);
        if (account == null) {
            return AppResult.fail("账号不存在");
        }
        if (teachingIdentity(account) != IdentityType.STUDENT) {
            return AppResult.fail("只能重置学生账号密码");
        }
        String temporaryPassword = AccountPasswords.temporaryPassword();
        accountRepository.updatePassword(account.accountId(), temporaryPassword,
                auth.user().accountId(), LocalDateTime.now());
        return AppResult.ok(new ResetPasswordResult(account.accountId(), account.account(),
                temporaryPassword), List.of("查看教学账号"));
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<ApplicationView>> listApplications(String credential, ApplicationQuery query) {
        AuthOutcome auth = authorize(credential, REVIEW_FORBIDDEN, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        int page = page(query == null ? null : query.page());
        int size = size(query == null ? null : query.size());
        String rawStatus = query == null ? null : query.status();
        // 支持“待审批 / 全部 / 已处理”以及具体状态；不再固定只查待审批，便于查看审批历史。
        PageResult<AccountApplication> result = isProcessedFilter(rawStatus)
                ? applicationRepository.findProcessed(IdentityType.TEACHING_ADMIN, SystemType.TEACHING, page, size)
                : applicationRepository.findApplications(IdentityType.TEACHING_ADMIN, SystemType.TEACHING,
                        parseApplicationStatus(rawStatus), page, size);
        List<ApplicationView> views = result.records().stream()
                .map(ApplicationView::of)
                .toList();
        return AppResult.ok(new PageResult<>(views, result.total(), result.page(), result.size()),
                List.of("审批账号申请"));
    }

    /** “已处理”不是 ApplicationStatus 枚举值，用独立分支读取非待审批记录。 */
    private boolean isProcessedFilter(String status) {
        if (status == null || status.isBlank()) {
            return false;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        return normalized.equals("PROCESSED") || normalized.equals("HANDLED")
                || status.contains("已处理");
    }

    private ApplicationStatus parseApplicationStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (normalized.equals("ALL") || status.contains("全部")) {
            return null;
        }
        if (status.contains("待审批") || status.contains("待处理")) {
            return ApplicationStatus.PENDING;
        }
        if (status.contains("已通过") || status.contains("通过")) {
            return ApplicationStatus.APPROVED;
        }
        if (status.contains("已拒绝") || status.contains("拒绝")) {
            return ApplicationStatus.REJECTED;
        }
        if (status.contains("退回")) {
            return ApplicationStatus.RETURNED;
        }
        try {
            return ApplicationStatus.valueOf(normalized);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    @Transactional
    public AppResult<ProvisionedAccountResult> reviewApplication(String credential, ReviewCommand command) {
        AuthOutcome auth = authorize(credential, REVIEW_FORBIDDEN, null);
        if (!auth.ok()) {
            return AppResult.fail(auth.message());
        }
        if (command == null || command.applicationId() == null) {
            return AppResult.fail("申请不存在");
        }
        Optional<AccountApplication> found = applicationRepository.findById(command.applicationId());
        if (found.isEmpty()) {
            return AppResult.fail("申请不存在");
        }
        AccountApplication application = found.get();
        if (application.system() != SystemType.TEACHING) {
            return AppResult.fail("只能审批教学系统账号申请");
        }
        if (application.status() != ApplicationStatus.PENDING) {
            return AppResult.fail("这条申请已经审批");
        }
        AccountRule.ApprovalAction action = parseAction(command.action());
        if (action == null) {
            return AppResult.fail("审批动作不合法");
        }
        // 教学管理员只处理教师/学生申请，不能借申请把教学管理员/系统管理员降级成学生建号。
        if (application.identity() != IdentityType.TEACHER
                && application.identity() != IdentityType.STUDENT) {
            return AppResult.fail("该申请不属于教学系统教师/学生账号");
        }
        if (command.identity() != null && command.identity() != application.identity()) {
            return AppResult.fail("不能修改申请身份");
        }
        IdentityType identity = command.identity() != null ? command.identity() : application.identity();
        if (action == AccountRule.ApprovalAction.APPROVE
                && identity != IdentityType.TEACHER && identity != IdentityType.STUDENT) {
            return AppResult.fail("教学账号身份只能是教师或学生");
        }

        LocalDateTime now = LocalDateTime.now();
        String operatorId = auth.user().accountId();
        ApplicationStatus nextStatus = accountRule.nextApplicationStatus(application.status(), action);
        if (nextStatus == null) {
            return AppResult.fail("这条申请已经审批");
        }
        // 退回补充必须写明原因，避免学生/教师收到无说明的退回。
        if (nextStatus == ApplicationStatus.RETURNED && isBlank(command.note())) {
            return AppResult.fail("请填写退回补充原因");
        }
        String approvedAccountId = null;
        String approvedLogin = null;
        String temporaryPassword = null;
        if (action == AccountRule.ApprovalAction.APPROVE) {
            String loginCode = application.account() == null ? null : application.account().trim();
            if (loginCode == null || loginCode.isEmpty()) {
                return AppResult.fail("申请缺少登录账号，无法批准");
            }
            if (accountRepository.findByAccount(loginCode).isPresent()) {
                return AppResult.fail("账号已经存在，无法批准该申请");
            }
            List<Role> roles = List.of(new Role(identity.name(), identity.displayName(), SystemType.TEACHING));
            temporaryPassword = AccountPasswords.temporaryPassword();
            approvedLogin = loginCode;
            approvedAccountId = accountRepository.save(new Account(null, loginCode, temporaryPassword,
                    application.name(), application.unit(), AccountStatus.ENABLED, roles));
            accountRepository.saveRoles(approvedAccountId, roles, operatorId, now);
        }
        applicationRepository.updateStatus(application.applicationId(), nextStatus, operatorId, now, command.note());
        if (approvedAccountId != null) {
            notifyApproved(approvedAccountId);
        }
        applicationRepository.saveApproval(new ApprovalRecord(null, application.applicationId(), action.name(),
                operatorId, now, command.note()));
        ProvisionedAccountResult provisioned = approvedAccountId == null ? null
                : new ProvisionedAccountResult(approvedAccountId, approvedLogin, temporaryPassword, true);
        return AppResult.ok(provisioned, List.of("查看教学账号"));
    }

    private void notifyApproved(String accountId) {
        try {
            notificationService.sendInApp(accountId, "您的教学系统账号申请已通过", "APPLICATION_APPROVED");
        } catch (RuntimeException ignored) {
        }
    }

    private AccountView toAccountView(Account account) {
        String className = teachingAdminRepository.findClassByStudentId(account.accountId())
                .map(TeachingClass::name)
                .orElse(null);
        return new AccountView(account.accountId(), account.account(), account.name(),
                teachingIdentity(account), account.status(), className);
    }

    private IdentityType teachingIdentity(Account account) {
        if (account.roles() == null) {
            return null;
        }
        return account.roles().stream()
                .filter(role -> role.system() == SystemType.TEACHING)
                .map(Role::code)
                .map(this::parseIdentity)
                .filter(item -> item != null)
                .findFirst()
                .orElse(null);
    }

    private IdentityType parseIdentity(String code) {
        if (code == null) {
            return null;
        }
        try {
            return IdentityType.valueOf(code.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private AccountStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return AccountStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private AccountRule.ApprovalAction parseAction(String action) {
        if (action == null || action.isBlank()) {
            return null;
        }
        try {
            return AccountRule.ApprovalAction.valueOf(action.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }


    private String teacherName(String teacherId) {
        if (teacherId == null || teacherId.isBlank()) {
            return null;
        }
        return accountRepository.findById(teacherId).map(Account::name).orElse(teacherId);
    }

    private AuthOutcome authorize(String credential, String forbidden, String classId) {
        LoginUser user = sessionRepository.findByCredential(credential)
                .orElseThrow(() -> new AuthException("登录已失效，请重新登录"));
        Account account = accountRepository.findById(user.accountId())
                .orElseThrow(() -> new AuthException("账号不存在"));
        if (!identityRule.isEnabled(account)) {
            return new AuthOutcome(false, "账号已停用，请联系管理员", user);
        }
        if (user.identity() != IdentityType.TEACHING_ADMIN
                || !identityRule.hasRole(account, IdentityType.TEACHING_ADMIN)) {
            return new AuthOutcome(false, forbidden, user);
        }
        DataScope scope = identityRule.resolveScope(user, null, classId);
        if (scope != DataScope.TEACHING_ACCOUNTS) {
            return new AuthOutcome(false, SCOPE_FORBIDDEN, user);
        }
        return new AuthOutcome(true, null, user);
    }

    private int page(Integer page) {
        return page == null || page <= 0 ? 1 : page;
    }

    private int size(Integer size) {
        return FunctionHelpers.normalizeSize(size);
    }

    private Optional<StoredFile> findImportFile(ImportCommand command) {
        return command == null || command.fileId() == null
                ? Optional.empty()
                : fileRepository.find(command.fileId());
    }

    private Analysis analyze(List<ParsedRow> rows) {
        List<Account> knownStudents = new ArrayList<>();
        List<ImportFailure> missingRows = new ArrayList<>();
        List<String> duplicateStudentNos = new ArrayList<>();
        List<String> unmatchedTeachers = new ArrayList<>();
        List<ImportFailure> unmatchedTeacherRows = new ArrayList<>();
        List<ImportRow> failures = new ArrayList<>();
        List<ParsedRow> validRows = new ArrayList<>();
        Set<String> classCodes = new LinkedHashSet<>();

        for (ParsedRow row : rows) {
            List<String> errors = new ArrayList<>();
            if (isBlank(row.className())) {
                addError(errors, "缺少班级名称");
            }
            if (isBlank(row.term())) {
                addError(errors, "缺少学期");
            }
            ImportRow checked = teachingAdminRule.checkRow(new ImportRow(
                    row.rowNo(), row.classNo(), row.studentNo(), row.name(), row.teacherNo(), errors));
            if (checked.errors() != null && !checked.errors().isEmpty()) {
                missingRows.add(new ImportFailure(row.rowNo(), String.join("；", checked.errors())));
                failures.add(checked);
                continue;
            }
            if (!teachingAdminRule.uniqueStudentNo(row.studentNo(), knownStudents)) {
                duplicateStudentNos.add(row.studentNo());
                failures.add(new ImportRow(row.rowNo(), row.classNo(), row.studentNo(), row.name(),
                        row.teacherNo(), List.of("学号重复")));
                continue;
            }
            if (!isBlank(row.teacherNo())) {
                Optional<String> teacherId = matchTeacher(row.teacherNo());
                if (teacherId.isEmpty()) {
                    if (!unmatchedTeachers.contains(row.teacherNo())) {
                        unmatchedTeachers.add(row.teacherNo());
                    }
                    String reason = "教师工号未匹配：" + row.teacherNo();
                    unmatchedTeacherRows.add(new ImportFailure(row.rowNo(), reason));
                    missingRows.add(new ImportFailure(row.rowNo(), reason));
                    failures.add(new ImportRow(row.rowNo(), row.classNo(), row.studentNo(),
                            row.name(), row.teacherNo(), List.of(reason)));
                    continue;
                }
            } else {
                boolean existingClassHasTeacher = teachingAdminRepository
                        .findClassByCode(row.classNo())
                        .map(TeachingClass::teacherId)
                        .map(id -> !isBlank(id))
                        .orElse(false);
                if (!existingClassHasTeacher) {
                    String reason = "缺少教师工号，无法确定班级负责教师";
                    missingRows.add(new ImportFailure(row.rowNo(), reason));
                    failures.add(new ImportRow(row.rowNo(), row.classNo(), row.studentNo(),
                            row.name(), row.teacherNo(), List.of(reason)));
                    continue;
                }
            }
            knownStudents.add(new Account(null, row.studentNo(), null, row.name(), null,
                    AccountStatus.ENABLED, List.of()));
            validRows.add(row);
            classCodes.add(row.classNo());
        }
        return new Analysis(validRows, missingRows, duplicateStudentNos, unmatchedTeachers,
                unmatchedTeacherRows, failures, classCodes);
    }

    private Optional<String> matchTeacher(String teacherNo) {
        if (isBlank(teacherNo)) {
            return Optional.empty();
        }
        return teachingAdminRule.matchTeacher(teacherNo,
                teachingAdminRepository.findByTeacherNo(teacherNo).map(List::of).orElse(List.of()));
    }

    private List<ParsedRow> parseRows(StoredFile file) {
        List<XlsxSheetReader.SheetRow> sheetRows = XlsxSheetReader.readFirstSheet(file.content());
        int headerIndex = -1;
        Map<String, Integer> columns = Map.of();
        for (int index = 0; index < sheetRows.size(); index++) {
            List<String> cells = sheetRows.get(index).cells();
            if (isBlankRow(cells)) {
                continue;
            }
            headerIndex = index;
            columns = mapHeader(cells);
            break;
        }
        if (headerIndex < 0) {
            throw new ImportFormatException("Excel 文件没有内容，请下载模板填写后再上传");
        }
        Map<String, Integer> headerColumns = columns;
        List<String> missingColumns = REQUIRED_COLUMNS.stream()
                .filter(column -> !headerColumns.containsKey(column))
                .toList();
        if (!missingColumns.isEmpty()) {
            throw new ImportFormatException("Excel 缺少必要列：" + String.join("、", missingColumns)
                    + "，请下载最新模板");
        }

        List<ParsedRow> rows = new ArrayList<>();
        for (int index = headerIndex + 1; index < sheetRows.size(); index++) {
            XlsxSheetReader.SheetRow sheetRow = sheetRows.get(index);
            if (isBlankRow(sheetRow.cells())) {
                continue;
            }
            rows.add(new ParsedRow(sheetRow.rowNumber(),
                    cell(sheetRow.cells(), columns.get(COLUMN_CLASS_NO)),
                    cell(sheetRow.cells(), columns.get(COLUMN_CLASS_NAME)),
                    cell(sheetRow.cells(), columns.get(COLUMN_TERM)),
                    cell(sheetRow.cells(), columns.get(COLUMN_STUDENT_NO)),
                    cell(sheetRow.cells(), columns.get(COLUMN_STUDENT_NAME)),
                    cell(sheetRow.cells(), columns.get(COLUMN_TEACHER_NO))));
        }
        return rows;
    }

    private static Map<String, Integer> mapHeader(List<String> cells) {
        Map<String, Integer> columns = new HashMap<>();
        for (int index = 0; index < cells.size(); index++) {
            String canonical = canonicalHeader(cells.get(index));
            if (canonical != null) {
                columns.putIfAbsent(canonical, index);
            }
        }
        return columns;
    }

    private static String canonicalHeader(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.replace("\uFEFF", "").replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        return HEADER_ALIASES.get(normalized);
    }

    private static Map<String, String> headerAliases() {
        Map<String, String> aliases = new HashMap<>();
        alias(aliases, COLUMN_CLASS_NO, "班级编号", "班级代码", "班级号", "classno", "classcode");
        alias(aliases, COLUMN_CLASS_NAME, "班级名称", "班级名", "classname");
        alias(aliases, COLUMN_TERM, "学期", "学年学期", "开课学期", "term");
        alias(aliases, COLUMN_TEACHER_NO, "负责教师工号", "教师工号", "工号", "负责教师", "teacherno");
        alias(aliases, COLUMN_STUDENT_NO, "学生学号", "学号", "studentno");
        alias(aliases, COLUMN_STUDENT_NAME, "学生姓名", "姓名", "studentname");
        return aliases;
    }

    private static void alias(Map<String, String> aliases, String canonical, String... names) {
        for (String name : names) {
            aliases.put(name.toLowerCase(Locale.ROOT), canonical);
        }
    }

    private static boolean isBlankRow(List<String> cells) {
        return cells == null || cells.stream().allMatch(value -> value == null || value.isBlank());
    }

    private static String cell(List<String> cells, Integer index) {
        if (index == null || index < 0 || index >= cells.size()) {
            return null;
        }
        String value = cells.get(index);
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static void addError(List<String> errors, String error) {
        if (!errors.contains(error)) {
            errors.add(error);
        }
    }

    private record ParsedRow(int rowNo, String classNo, String className, String term,
                             String studentNo, String name, String teacherNo) {
    }

    private record Analysis(
            List<ParsedRow> validRows,
            List<ImportFailure> missingRows,
            List<String> duplicateStudentNos,
            List<String> unmatchedTeachers,
            List<ImportFailure> unmatchedTeacherRows,
            List<ImportRow> failures,
            Set<String> classCodes) {

        private Map<Integer, String> reasons() {
            Map<Integer, String> result = new HashMap<>();
            for (ImportRow failure : failures) {
                if (failure.errors() != null && !failure.errors().isEmpty()) {
                    result.put(failure.rowNo(), String.join("；", failure.errors()));
                }
            }
            return result;
        }
    }

    private record AuthOutcome(boolean ok, String message, LoginUser user) {
    }
}
