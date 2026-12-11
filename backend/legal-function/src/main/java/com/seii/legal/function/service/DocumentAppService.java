package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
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
                return AppResult.ok(duplicateResult(existing));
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
            return AppResult.ok(duplicateResult(duplicate.existing()));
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
        CaseInfo caseInfo = documentRepository.findCaseInfo(documentId).orElse(null);
        return AppResult.ok(new DocumentDetailView(
                document.documentId(),
                document.title(),
                document.caseNo(),
                document.documentType(),
                document.reasonText(),
                CaseInfoView.from(caseInfo),
                caseInfo == null ? null : caseInfo.filledBy(),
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
        if (documentRepository.findById(documentId).isEmpty()) {
            return AppResult.fail("文书不存在");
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
        // 教师只管理教学系统文书，避免把标注系统文书混入教师端列表
        SystemType scope = auth.user().identity() == IdentityType.TEACHER
                ? SystemType.TEACHING
                : system;
        PageResult<Document> found = documentRepository.search(keyword, scope, safePage, safeSize);
        if (found == null) {
            return AppResult.ok(new PageResult<>(List.of(), 0, safePage, safeSize));
        }
        List<DocumentListItemView> records = found.records().stream()
                .map(document -> new DocumentListItemView(
                        document.documentId(),
                        document.title(),
                        document.caseNo(),
                        document.documentType(),
                        null))
                .toList();
        return AppResult.ok(new PageResult<>(records, found.total(), found.page(), found.size()));
    }

    private DocumentUploadResult duplicateResult(Document existing) {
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
        return content.substring(start, end);
    }

    private static String annotationRange(TaskRule.TextRange range) {
        return range == null ? "0,0" : range.start() + "," + range.end();
    }

    private Auth authorize(String credential, Set<IdentityType> allowed, String forbiddenMessage) {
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
        IdentityType identity = user.identity();
        if (identity == null
                || !allowed.contains(identity)
                || !identityRule.hasRole(account, identity)) {
            return new Auth(user, account, forbiddenMessage);
        }
        return new Auth(user, account, null);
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

    private record Auth(LoginUser user, Account account, String failure) {
    }
}
