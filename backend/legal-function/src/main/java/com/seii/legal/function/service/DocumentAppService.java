package com.seii.legal.function.service;

import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.DuplicateDocumentException;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.function.dto.document.CaseInfoView;
import com.seii.legal.function.dto.document.DeleteDocumentCommand;
import com.seii.legal.function.dto.document.DocumentDetailView;
import com.seii.legal.function.dto.document.DocumentListItemView;
import com.seii.legal.function.dto.document.DocumentUploadResult;
import com.seii.legal.function.dto.document.SaveCaseInfoCommand;
import com.seii.legal.function.dto.document.UpdateReasonTextCommand;
import com.seii.legal.function.dto.document.UploadDocumentCommand;
import com.seii.legal.function.support.FileUploadValidator;
import com.seii.legal.function.support.FunctionHelpers;
import com.seii.legal.rule.identity.IdentityRule;
import com.seii.legal.rule.task.TaskRule;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DocumentAppService {

    private static final Set<IdentityType> MANAGE_IDENTITIES = Set.of(
            IdentityType.TASK_MANAGER, IdentityType.TEACHER);
    private static final Set<IdentityType> VIEW_IDENTITIES = Set.of(
            IdentityType.TASK_MANAGER,
            IdentityType.TEACHER,
            IdentityType.ANNOTATOR,
            IdentityType.ARBITER,
            IdentityType.ADMIN);
    private static final String MANAGE_FORBIDDEN = "只有任务管理者或教师可以管理文书";
    private static final String VIEW_FORBIDDEN = "当前身份不能查看文书";
    private static final String WRITE_FORBIDDEN = "无权修改或删除该文书";
    private static final String READ_FORBIDDEN = "无权查看该文书";

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final DocumentRepository documentRepository;
    private final FileRepository fileRepository;
    private final TaskRule taskRule;
    private final IdentityRule identityRule;

    public DocumentAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            DocumentRepository documentRepository,
            FileRepository fileRepository,
            TaskRule taskRule,
            IdentityRule identityRule) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.documentRepository = documentRepository;
        this.fileRepository = fileRepository;
        this.taskRule = taskRule;
        this.identityRule = identityRule;
    }

    @Transactional
    public AppResult<DocumentUploadResult> upload(String credential, UploadDocumentCommand command) {
        Auth auth = authorize(credential, MANAGE_IDENTITIES, MANAGE_FORBIDDEN);
        if (auth.failure() != null) {
            return AppResult.fail(auth.failure());
        }
        if (command == null) {
            return AppResult.fail("请上传文书文件");
        }
        String fileId = command.fileId();
        String fileName = command.fileName();
        String format = command.format();
        String content = command.content();
        byte[] bytes;
        if (fileId != null && !fileId.isBlank()) {
            StoredFile stored = fileRepository.find(fileId).orElse(null);
            if (stored == null) {
                return AppResult.fail("文件不存在");
            }
            if (stored.uploaderId() != null
                    && !auth.user().accountId().equals(stored.uploaderId())) {
                return AppResult.fail("只能使用自己上传的文件");
            }
            fileName = firstNonBlank(stored.fileName(), fileName);
            format = firstNonBlank(stored.format(), format);
            bytes = stored.content() == null
                    ? (content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8))
                    : stored.content();
            if (bytes.length == 0) {
                return AppResult.fail(FileUploadValidator.EMPTY_CONTENT);
            }
            if (content == null || content.isBlank()) {
                content = new String(bytes, StandardCharsets.UTF_8);
            }
        } else {
            if (content == null) {
                return AppResult.fail("请上传文书文件");
            }
            if (content.isBlank()) {
                return AppResult.fail(FileUploadValidator.EMPTY_CONTENT);
            }
            bytes = content.getBytes(StandardCharsets.UTF_8);
        }
        String invalid = FileUploadValidator.validateDocument(fileName, format, bytes);
        if (invalid != null) {
            return AppResult.fail(invalid);
        }
        String documentType = taskRule.recognizeDocumentType(command.type(), bytes);
        if (documentType == null || documentType.isBlank()) {
            documentType = command.type();
        }
        TaskRule.TextRange range = content == null || content.isBlank()
                ? null : taskRule.locateReasoning(content, documentType);
        String reasonText = extractReasonText(content, range);
        String annotationRange = annotationRange(range);
        CaseInfo parsedInfo = content == null || content.isBlank()
                ? null : taskRule.parseCaseInfo(content, documentType);
        String caseNo = firstNonBlank(
                parsedInfo == null ? null : parsedInfo.caseNo(),
                command.caseNo());
        if (caseNo != null) {
            Document existing = documentRepository.findByCaseNo(caseNo).orElse(null);
            if (existing != null) {
                return AppResult.ok(duplicateResult(existing, auth));
            }
        }
        LocalDateTime now = LocalDateTime.now();
        String storedFileId = fileId;
        if (storedFileId == null || storedFileId.isBlank()) {
            storedFileId = fileRepository.save(fileName, format, bytes, auth.user().accountId(), now, "DOCUMENT");
        }
        String title = firstNonBlank(
                parsedInfo == null ? null : parsedInfo.caseName(),
                command.title(),
                fileName);
        Document document = new Document(
                null,
                title,
                caseNo,
                documentType,
                content,
                storedFileId,
                auth.user().accountId(),
                now,
                null,
                auth.user().system(),
                reasonText,
                annotationRange);
        String documentId;
        try {
            documentId = documentRepository.save(document);
        } catch (DuplicateDocumentException duplicate) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return AppResult.ok(duplicateResult(duplicate.existing(), auth));
        }
        CaseInfo caseInfo = withMeta(
                withCaseNo(parsedInfo, caseNo), documentId, true, false, auth.user().accountId(), now);
        documentRepository.saveCaseInfo(documentId, caseInfo, true, false, auth.user().accountId(), now);
        return AppResult.ok(new DocumentUploadResult(
                documentId,
                title,
                caseNo,
                reasonText,
                CaseInfoView.from(caseInfo),
                false,
                null));
    }

    @Transactional(readOnly = true)
    public AppResult<DocumentDetailView> detail(String credential, String documentId) {
        Auth auth = authorize(credential, VIEW_IDENTITIES, VIEW_FORBIDDEN);
        if (auth.failure() != null) {
            return AppResult.fail(auth.failure());
        }
        Document document = documentRepository.findById(documentId).orElse(null);
        if (document == null) {
            return AppResult.fail("文书不存在");
        }
        String denied = readDeniedReason(document, auth);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        CaseInfo caseInfo = documentRepository.findCaseInfo(documentId).orElse(null);
        String filledBy = caseInfo == null ? null : caseInfo.filledBy();
        String filledByName = filledBy == null || filledBy.isBlank() ? null
                : accountRepository.findById(filledBy)
                        .map(Account::name)
                        .filter(name -> name != null && !name.isBlank())
                        .orElse(null);
        return AppResult.ok(new DocumentDetailView(
                document.documentId(),
                document.title(),
                document.caseNo(),
                document.documentType(),
                document.reasonText(),
                CaseInfoView.from(caseInfo),
                filledBy,
                filledByName,
                caseInfo == null ? null : caseInfo.filledAt()));
    }

    @Transactional
    public AppResult<Void> saveCaseInfo(String credential, String documentId, SaveCaseInfoCommand command) {
        Auth auth = authorize(credential, MANAGE_IDENTITIES, MANAGE_FORBIDDEN);
        if (auth.failure() != null) {
            return AppResult.fail(auth.failure());
        }
        if (command == null || command.caseInfo() == null) {
            return AppResult.fail("案件信息不能为空");
        }
        Document document = documentRepository.findById(documentId).orElse(null);
        if (document == null) {
            return AppResult.fail("文书不存在");
        }
        String denied = writeDeniedReason(document, auth);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        LocalDateTime now = LocalDateTime.now();
        CaseInfo caseInfo = withMeta(
                command.caseInfo().toEntity(), documentId, false, true, auth.user().accountId(), now);
        List<String> missing = taskRule.checkCaseInfo(document.documentType(), caseInfo);
        if (missing != null && !missing.isEmpty()) {
            String message = missing.stream()
                    .map(item -> item + "不能为空")
                    .reduce((left, right) -> left + "、" + right)
                    .orElse("案件信息不能为空");
            return AppResult.fail(message);
        }
        documentRepository.saveCaseInfo(documentId, caseInfo, false, true, auth.user().accountId(), now);
        return AppResult.ok(null);
    }

    /** 任务管理者（或上传者/教师/管理员）手工修正自动提取的裁判理由原文。 */
    @Transactional
    public AppResult<Void> updateReasonText(String credential, String documentId, UpdateReasonTextCommand command) {
        Auth auth = authorize(credential, MANAGE_IDENTITIES, MANAGE_FORBIDDEN);
        if (auth.failure() != null) {
            return AppResult.fail(auth.failure());
        }
        if (command == null || command.reasonText() == null || command.reasonText().trim().isBlank()) {
            return AppResult.fail("请填写裁判理由原文");
        }
        Document document = documentRepository.findById(documentId).orElse(null);
        if (document == null) {
            return AppResult.fail("文书不存在");
        }
        String denied = writeDeniedReason(document, auth);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        String text = command.reasonText().replace("\r\n", "\n").replace('\r', '\n').trim();
        if (text.length() > 200000) {
            return AppResult.fail("裁判理由原文不能超过 200000 个字符");
        }
        documentRepository.updateReasonText(documentId, text);
        return AppResult.ok(null, List.of("查看文书详情"));
    }

    @Transactional
    public AppResult<Void> delete(String credential, String documentId, DeleteDocumentCommand command) {
        Auth auth = authorize(credential, MANAGE_IDENTITIES, MANAGE_FORBIDDEN);
        if (auth.failure() != null) {
            return AppResult.fail(auth.failure());
        }
        Document document = documentRepository.findById(documentId).orElse(null);
        if (document == null) {
            return AppResult.fail("文书不存在");
        }
        String denied = writeDeniedReason(document, auth);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        if (documentRepository.isReferenced(documentId)) {
            String reason = command == null || command.reason() == null
                    ? "" : command.reason().trim();
            documentRepository.archive(documentId, auth.user().accountId(),
                    reason.isBlank() ? "文书已删除（归档）" : reason, LocalDateTime.now());
            return AppResult.ok(null, List.of("查看文书列表"));
        }
        documentRepository.delete(documentId);
        return AppResult.ok(null);
    }

    @Transactional(readOnly = true)
    public AppResult<CaseInfoView> caseInfo(String credential, String documentId) {
        Auth auth = authorize(credential, VIEW_IDENTITIES, VIEW_FORBIDDEN);
        if (auth.failure() != null) {
            return AppResult.fail(auth.failure());
        }
        Document document = documentRepository.findById(documentId).orElse(null);
        if (document == null) {
            return AppResult.fail("文书不存在");
        }
        String denied = readDeniedReason(document, auth);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        CaseInfo caseInfo = documentRepository.findCaseInfo(documentId).orElse(null);
        if (caseInfo == null) {
            return AppResult.fail("案件信息不存在");
        }
        return AppResult.ok(CaseInfoView.from(caseInfo));
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<DocumentListItemView>> list(
            String credential,
            String keyword,
            SystemType system,
            int page,
            int size) {
        Auth auth = authorize(credential, MANAGE_IDENTITIES, MANAGE_FORBIDDEN);
        if (auth.failure() != null) {
            return AppResult.fail(auth.failure());
        }
        int safePage = FunctionHelpers.normalizePage(page);
        int safeSize = FunctionHelpers.normalizeSize(size);
        // 列表必须与对象级读权限一致：只返回自己上传、自己任务引用或自己班级题目引用的文书。
        // 教师只管理教学系统文书，避免把标注系统文书混入教师端列表。
        String accountId = auth.user().accountId();
        PageResult<Document> found = auth.user().identity() == IdentityType.TEACHER
                ? documentRepository.searchVisible(
                        keyword, SystemType.TEACHING, accountId, false, true, safePage, safeSize)
                : documentRepository.searchVisible(
                        keyword, system, accountId, true, false, safePage, safeSize);
        if (found == null) {
            return AppResult.ok(new PageResult<>(List.of(), 0, safePage, safeSize));
        }
        List<DocumentListItemView> records = found.records().stream()
                .map(document -> new DocumentListItemView(
                        document.documentId(),
                        document.title(),
                        document.caseNo(),
                        document.documentType()))
                .toList();
        return AppResult.ok(new PageResult<>(records, found.total(), found.page(), found.size()));
    }

    private DocumentUploadResult duplicateResult(Document existing, Auth auth) {
        if (readDeniedReason(existing, auth) != null) {
            // 案号重复只说明库里已存在同一案号；在无法确认归属时不得回吐他人文书标题、理由与案件信息。
            return new DocumentUploadResult(
                    null, null, existing.caseNo(), null, null, true, null);
        }
        CaseInfo caseInfo = documentRepository.findCaseInfo(existing.documentId()).orElse(null);
        return new DocumentUploadResult(
                existing.documentId(),
                existing.title(),
                existing.caseNo(),
                existing.reasonText(),
                CaseInfoView.from(caseInfo),
                true,
                existing.documentId());
    }

    private static String extractReasonText(String content, TaskRule.TextRange range) {
        if (content == null || content.isBlank() || range == null) {
            return "";
        }
        int start = Math.max(0, Math.min(content.length(), range.start()));
        int end = Math.max(start, Math.min(content.length(), range.end()));
        String text = content.substring(start, end).trim();
        // 自动截到“判决如下/裁定如下”前时，末尾常残留半句逗号或冒号，清理掉避免看起来像被硬截断。
        while (text.endsWith("，") || text.endsWith(",") || text.endsWith("：") || text.endsWith(":")
                || text.endsWith("、") || text.endsWith("；") || text.endsWith(";")) {
            text = text.substring(0, text.length() - 1).trim();
        }
        return text;
    }

    private static String annotationRange(TaskRule.TextRange range) {
        return range == null ? "0,0" : range.start() + "," + range.end();
    }

    /**
     * 写操作对象级授权：上传者本人、引用该文书的自己任务、自己班级的教学文书、管理员。
     * 归属无法确认时一律拒绝，不能只凭登录身份放行。
     */
    private String writeDeniedReason(Document document, Auth auth) {
        if (auth == null || auth.user() == null || document == null) {
            return WRITE_FORBIDDEN;
        }
        String accountId = auth.user().accountId();
        DataScope scope = auth.scope();
        if (scope == DataScope.ALL_TASKS
                && auth.user().identity() == IdentityType.ADMIN) {
            return null;
        }
        if (accountId.equals(document.uploaderId())) {
            return null;
        }
        if (auth.user().identity() == IdentityType.TASK_MANAGER
                && scope == DataScope.OWN_TASKS) {
            boolean ownTask = documentRepository.findReferencingTasks(document.documentId()).stream()
                    .anyMatch(task -> accountId.equals(task.publisherId()));
            return ownTask ? null : "只能修改自己任务引用的文书";
        }
        if (auth.user().identity() == IdentityType.TEACHER
                && scope == DataScope.OWN_CLASS) {
            boolean ownTeachingDocument = document.sourceSystem() == SystemType.TEACHING
                    && documentRepository.isTeachingDocumentOwnedBy(
                            document.documentId(), accountId);
            return ownTeachingDocument ? null : "只能修改自己上传或自己班级的教学文书";
        }
        return WRITE_FORBIDDEN;
    }

    /**
     * 读操作对象级授权：管理员、上传者、自己任务/参与任务的文书、自己班级的教学文书。
     * 防止只凭 documentId 绕过 DataScope 读到他人案件全文。
     */
    private String readDeniedReason(Document document, Auth auth) {
        if (auth == null || auth.user() == null || document == null) {
            return READ_FORBIDDEN;
        }
        String accountId = auth.user().accountId();
        DataScope scope = auth.scope();
        if (scope == DataScope.ALL_TASKS
                && auth.user().identity() == IdentityType.ADMIN) {
            return null;
        }
        if (accountId.equals(document.uploaderId())) {
            return null;
        }
        IdentityType identity = auth.user().identity();
        List<AnnotationTask> referencing = documentRepository.findReferencingTasks(document.documentId());
        if (identity == IdentityType.TASK_MANAGER && scope == DataScope.OWN_TASKS) {
            boolean ownTask = referencing.stream()
                    .anyMatch(task -> accountId.equals(task.publisherId()));
            return ownTask ? null : READ_FORBIDDEN;
        }
        if (identity == IdentityType.ANNOTATOR || identity == IdentityType.ARBITER) {
            boolean participant = referencing.stream().anyMatch(task ->
                    accountId.equals(task.arbiterId())
                            || accountId.equals(task.effectiveFinalReviewerId())
                            || (task.annotatorIds() != null
                                    && task.annotatorIds().contains(accountId)));
            return participant ? null : READ_FORBIDDEN;
        }
        if (identity == IdentityType.TEACHER && scope == DataScope.OWN_CLASS) {
            boolean ownTeachingDocument = document.sourceSystem() == SystemType.TEACHING
                    && documentRepository.isTeachingDocumentOwnedBy(
                            document.documentId(), accountId);
            return ownTeachingDocument ? null : READ_FORBIDDEN;
        }
        return READ_FORBIDDEN;
    }

    private Auth authorize(String credential, Set<IdentityType> allowed, String forbiddenMessage) {
        LoginUser user = sessionRepository.findByCredential(credential).orElse(null);
        if (user == null) {
            return new Auth(null, null, null, "登录已失效，请重新登录");
        }
        Account account = accountRepository.findById(user.accountId()).orElse(null);
        if (account == null) {
            return new Auth(user, null, null, "账号不存在");
        }
        if (!identityRule.isEnabled(account)) {
            return new Auth(user, account, null, "账号已停用，请联系管理员");
        }
        IdentityType identity = user.identity();
        if (identity == null
                || !allowed.contains(identity)
                || !identityRule.hasRole(account, identity)) {
            return new Auth(user, account, null, forbiddenMessage);
        }
        // 真正消费 DataScope：写/读授权不再只依赖身份白名单。
        DataScope scope = identityRule.resolveScope(user, null, null);
        return new Auth(user, account, scope, null);
    }

    private static CaseInfo withCaseNo(CaseInfo caseInfo, String caseNo) {
        if (caseInfo == null) {
            return new CaseInfo(
                    null, caseNo, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, false, false, null, null);
        }
        if (Objects.equals(caseInfo.caseNo(), caseNo)) {
            return caseInfo;
        }
        return new CaseInfo(
                caseInfo.documentId(),
                caseNo,
                caseInfo.court(),
                caseInfo.level(),
                caseInfo.trial(),
                caseInfo.date(),
                caseInfo.nature(),
                caseInfo.cause(),
                caseInfo.resultType(),
                caseInfo.caseType(),
                caseInfo.caseName(),
                caseInfo.publishDate(),
                caseInfo.storageNo(),
                caseInfo.relatedLaws(),
                caseInfo.judgePoints(),
                caseInfo.judgeGist(),
                caseInfo.autoParsed(),
                caseInfo.manualEdited(),
                caseInfo.filledBy(),
                caseInfo.filledAt());
    }

    private static CaseInfo withMeta(
            CaseInfo caseInfo,
            String documentId,
            boolean autoParsed,
            boolean manualEdited,
            String filledBy,
            LocalDateTime filledAt) {
        if (caseInfo == null) {
            return new CaseInfo(
                    documentId, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, autoParsed, manualEdited, filledBy, filledAt);
        }
        return new CaseInfo(
                documentId,
                caseInfo.caseNo(),
                caseInfo.court(),
                caseInfo.level(),
                caseInfo.trial(),
                caseInfo.date(),
                caseInfo.nature(),
                caseInfo.cause(),
                caseInfo.resultType(),
                caseInfo.caseType(),
                caseInfo.caseName(),
                caseInfo.publishDate(),
                caseInfo.storageNo(),
                caseInfo.relatedLaws(),
                caseInfo.judgePoints(),
                caseInfo.judgeGist(),
                autoParsed,
                manualEdited,
                filledBy,
                filledAt);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private record Auth(LoginUser user, Account account, DataScope scope, String failure) {
    }
}
