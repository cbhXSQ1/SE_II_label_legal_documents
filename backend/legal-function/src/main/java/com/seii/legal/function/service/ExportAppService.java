package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.ExportFile;
import com.seii.legal.data.entity.ExportRecord;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AdjudicationRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.ExportRepository;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.export.ExportCommand;
import com.seii.legal.function.dto.export.ExportResult;
import com.seii.legal.function.dto.export.ExportTaskListView;
import com.seii.legal.function.dto.export.ExportTaskView;
import com.seii.legal.function.dto.export.ImportCommand;
import com.seii.legal.function.dto.export.ImportResult;
import com.seii.legal.rule.export.ExportRule;
import com.seii.legal.rule.identity.IdentityRule;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExportAppService {

    private static final String EXPORT_FORBIDDEN = "只有任务管理者可以导出";
    private static final String DUPLICATE_IMPORT = "该导出包已经导入过";
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final IdentityRule identityRule;
    private final TaskRepository taskRepository;
    private final ExportRepository exportRepository;
    private final FileRepository fileRepository;
    private final AdjudicationRepository adjudicationRepository;
    private final AnnotationRepository annotationRepository;
    private final DocumentRepository documentRepository;
    private final GuideRepository guideRepository;
    private final ExportRule exportRule;
    private final TaskLifecycleService taskLifecycle;

    public ExportAppService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            IdentityRule identityRule,
            TaskRepository taskRepository,
            ExportRepository exportRepository,
            FileRepository fileRepository,
            AdjudicationRepository adjudicationRepository,
            AnnotationRepository annotationRepository,
            DocumentRepository documentRepository,
            GuideRepository guideRepository,
            ExportRule exportRule,
            TaskLifecycleService taskLifecycle) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.identityRule = identityRule;
        this.taskRepository = taskRepository;
        this.exportRepository = exportRepository;
        this.fileRepository = fileRepository;
        this.adjudicationRepository = adjudicationRepository;
        this.annotationRepository = annotationRepository;
        this.documentRepository = documentRepository;
        this.guideRepository = guideRepository;
        this.exportRule = exportRule;
        this.taskLifecycle = taskLifecycle;
    }

    @Transactional(readOnly = true)
    public AppResult<ExportTaskListView> exportableTasks(String credential) {
        AuthAttempt auth = authenticate(credential);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        String managerId = auth.user().accountId();
        PageResult<AnnotationTask> page = taskRepository.findByManager(managerId, 1, 1000);
        List<ExportTaskView> tasks = new ArrayList<>();
        if (page != null && page.records() != null) {
            for (AnnotationTask task : page.records()) {
                if (task.status() != TaskStatus.CONFIRMED || !managerId.equals(task.publisherId())) {
                    continue;
                }
                FinalVersion version = findFinalVersion(task).orElse(null);
                if (version == null) {
                    continue;
                }
                String confirmedAt = version.confirmedAt() == null
                        ? null : version.confirmedAt().format(TIME_FORMAT);
                int annotatorCount = task.annotatorIds() == null ? 0 : task.annotatorIds().size();
                List<String> documentIds = task.documentIds() == null ? List.of() : task.documentIds();
                List<String> documentTitles = documentIds.stream()
                        .map(documentId -> documentRepository.findById(documentId)
                                .map(Document::title).orElse(documentId))
                        .toList();
                CutVersion cut = version.cutVersionId() == null ? null
                        : annotationRepository.findCutVersion(version.cutVersionId()).orElse(null);
                int cutCount = cut == null || cut.cutPoints() == null ? 0 : cut.cutPoints().size();
                int elementCount = version.elementVersionId() == null ? 0
                        : annotationRepository.findElementsByVersion(version.elementVersionId()).size();
                int relationCount = version.relationVersionId() == null ? 0
                        : annotationRepository.findRelationsByVersion(version.relationVersionId()).size();
                int submissionCount = submissions(version, task).size();
                List<ExportRecord> records = exportRepository.findRecords(task.taskId());
                String lastExportedAt = records == null ? null : records.stream()
                        .map(ExportRecord::exportedAt)
                        .filter(java.util.Objects::nonNull)
                        .max(LocalDateTime::compareTo)
                        .map(time -> time.format(TIME_FORMAT))
                        .orElse(null);
                tasks.add(new ExportTaskView(task.taskId(), task.name(), confirmedAt,
                        annotatorCount, task.guideVersion(),
                        documentIds.size(), String.join("、", documentTitles),
                        cutCount, elementCount, relationCount, submissionCount,
                        records != null && !records.isEmpty(), lastExportedAt));
            }
        }
        return AppResult.ok(new ExportTaskListView(tasks));
    }

    @Transactional
    public AppResult<ExportResult> create(String credential, ExportCommand command) {
        AuthAttempt auth = authenticate(credential);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        AnnotationTask task = taskRepository.findById(command.taskId()).orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        String managerId = auth.user().accountId();
        if (!managerId.equals(task.publisherId())) {
            return AppResult.fail("只能导出自己创建的任务");
        }
        if (task.status() != TaskStatus.CONFIRMED) {
            return AppResult.fail("请先确认最终版本");
        }
        FinalVersion version = findFinalVersion(task).orElse(null);
        if (version == null) {
            return AppResult.fail("最终版本不存在");
        }
        if (command.requestId() == null || command.requestId().isBlank()) {
            return AppResult.fail("请求标识不能为空");
        }
        String fileName = zipFileName(command.fileName());
        List<String> existing = exportRepository.findRecords(command.taskId()).stream()
                .map(ExportRecord::fileName)
                .toList();
        if (exportRule.fileNameExists(fileName, existing)) {
            return AppResult.fail("文件名已经存在");
        }
        version = resolveVersions(version);
        exportRule.assemble(version, command.content());
        LocalDateTime now = LocalDateTime.now();
        String guideVersion = firstNonBlank(task.guideVersion(), version.guideVersion());
        GuideVersion guide = blank(guideVersion)
                ? null : guideRepository.findVersion(guideVersion).orElse(null);
        List<String> documentIds = task.documentIds() == null ? List.of() : task.documentIds();
        if (documentIds.size() != 1) {
            // 导出格式与最终版本按单文书组织；多文书任务若只导第一份会与 manifest 声明矛盾。
            return AppResult.fail("多文书任务暂不支持整体导出，请按文书分别导出");
        }
        String documentId = documentIds.isEmpty() ? version.documentId() : documentIds.get(0);
        Document document = blank(documentId)
                ? null : documentRepository.findById(documentId).orElse(null);
        String documentTitle = document == null ? null : document.title();
        List<ExportRule.Annotator> annotators = annotators(task.annotatorIds());
        ExportRule.Annotator arbiter = annotator(task.arbiterId());
        String exportedAt = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        List<Submission> submissions = submissions(version, task);
        CutVersion cutVersion = blank(version.cutVersionId())
                ? null : annotationRepository.findCutVersion(version.cutVersionId()).orElse(null);
        List<Element> elements = blank(version.elementVersionId())
                ? List.of() : annotationRepository.findElementsByVersion(version.elementVersionId());
        List<Relation> relations = blank(version.relationVersionId())
                ? List.of() : annotationRepository.findRelationsByVersion(version.relationVersionId());
        Diagram diagram = blank(version.diagramId())
                ? null : annotationRepository.findDiagram(version.diagramId()).orElse(null);
        byte[] bytes = exportRule.toPackage(new ExportRule.ExportPackageContext(
                version,
                task.taskId(),
                task.name(),
                guideVersion,
                documentIds,
                documentId,
                documentTitle,
                annotators,
                arbiter,
                guide,
                exportedAt,
                command.dataFormat(),
                command.diagramFormat(),
                command.content(),
                submissions,
                cutVersion,
                elements,
                relations,
                diagram));
        if (bytes == null || bytes.length == 0) {
            return AppResult.fail("导出包生成失败");
        }
        String fileId = fileRepository.save(fileName, "ZIP", bytes, managerId, now, "EXPORT");
        ExportRecord record = new ExportRecord(
                null,
                managerId,
                now,
                command.taskId(),
                guideVersion,
                fileName,
                "ZIP",
                "application/zip",
                command.dataFormat(),
                command.diagramFormat(),
                fileId);
        String exportId = exportRepository.saveRecord(record, command.requestId());
        ExportFile file = new ExportFile(
                fileId,
                exportId,
                fileName,
                "ZIP",
                bytes,
                now);
        exportRepository.saveFile(file, exportId);
        return AppResult.ok(new ExportResult(exportId, "/app/file/" + fileId, fileName),
                List.of("下载导出文件", "查看导出历史"));
    }

    @Transactional
    public AppResult<ImportResult> importFile(String credential, ImportCommand command) {
        AuthAttempt auth = authenticate(credential);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command.fileId() == null || command.fileId().isBlank()) {
            return AppResult.fail("文件不存在");
        }
        StoredFile file = fileRepository.find(command.fileId()).orElse(null);
        if (file == null) {
            return AppResult.fail("文件不存在");
        }
        if (file.uploaderId() != null && !file.uploaderId().equals(auth.user().accountId())) {
            return AppResult.fail("只能导入自己上传的导出包");
        }
        ExportRule.ImportPreview preview = exportRule.parseImport(file.content());
        if (preview == null) {
            return AppResult.fail("导入文件解析失败");
        }
        if (preview.errors() != null && !preview.errors().isEmpty()) {
            return AppResult.fail("导入失败：" + String.join("；", preview.errors()));
        }
        String guideVersion = blank(preview.guideVersion()) ? null : preview.guideVersion().trim();
        boolean guideVersionAvailable = guideVersion != null
                && guideRepository.findVersion(guideVersion).isPresent();
        List<String> warnings = new ArrayList<>();
        if (guideVersion != null && !guideVersionAvailable) {
            warnings.add("本系统尚未导入指南版本 " + guideVersion
                    + "，请先导入该版本再导入此任务");
        }
        List<String> annotatorIds = resolveAnnotators(preview, warnings);
        if (!blank(preview.arbiterId()) && accountRepository.findById(preview.arbiterId()).isEmpty()) {
            warnings.add("裁定员 " + display(preview.arbiterName(), preview.arbiterId())
                    + " 未找到对应账号，已保留标识");
        }
        preview = withWarnings(preview, warnings);
        List<String> documentIds = new ArrayList<>(preview.documentIds());
        if (documentIds.isEmpty() && !blank(preview.documentId())) {
            documentIds.add(preview.documentId().trim());
        }
        if (documentIds.size() > 1) {
            return AppResult.fail("导出包包含多份文书，暂不支持导入");
        }
        if (documentIds.size() == 1
                && documentRepository.findById(documentIds.get(0)).isEmpty()) {
            return AppResult.fail("导出包引用的文书在本系统不存在：" + documentIds.get(0));
        }
        String fingerprint = blank(preview.fingerprint()) ? null : preview.fingerprint().trim();
        if (fingerprint == null) {
            return AppResult.fail("导入文件缺少去重标识，请使用系统最新导出的 ZIP 包");
        }
        if (exportRepository.importFingerprintExists(fingerprint)) {
            return AppResult.fail(DUPLICATE_IMPORT);
        }
        LocalDateTime now = LocalDateTime.now();
        if (!exportRepository.claimImportFingerprint(
                fingerprint, auth.user().accountId(), command.fileId(), now)) {
            return AppResult.fail(DUPLICATE_IMPORT);
        }
        AnnotationTask draft = new AnnotationTask(
                null,
                SystemType.ANNOTATION,
                importTaskName(preview.taskName()),
                importDescription(preview),
                now.plusDays(7),
                guideVersion,
                documentIds,
                annotatorIds,
                blank(preview.arbiterId()) ? null : preview.arbiterId().trim(),
                TaskStatus.DRAFT,
                true,
                auth.user().accountId(),
                null,
                null);
        String taskId = taskRepository.save(draft);
        // 导入的草稿同样进入统一轮次模型，发布后可直接标注。
        taskLifecycle.ensureRounds(taskId, documentIds, draft.workflow());
        exportRepository.bindImportFingerprint(fingerprint, taskId);
        return AppResult.ok(new ImportResult(taskId, draft.name(), preview, guideVersionAvailable),
                List.of("修改任务", "发布任务"));
    }

    /** 导入任务默认加“（导入）”后缀，避免与源任务同名难以区分。 */
    private String importTaskName(String taskName) {
        String name = blank(taskName) ? "导入任务" : taskName.trim();
        return name.endsWith("（导入）") ? name : name + "（导入）";
    }

    /**
     * 补齐最终版本缺失的切分/要素/关系/图示标识：优先使用最终版本记录，缺失时回退到轮次最新版本。
     * 导出的 annotations.json / TSV 依赖这些标识定位真实数据。
     */
    private FinalVersion resolveVersions(FinalVersion version) {
        if (version == null) {
            return null;
        }
        CutVersion cut = blank(version.cutVersionId())
                ? null : annotationRepository.findCutVersion(version.cutVersionId()).orElse(null);
        if (cut == null && !blank(version.roundId())) {
            cut = annotationRepository.findCutVersionByRound(version.roundId(), null).orElse(null);
        }
        String cutVersionId = firstNonBlank(version.cutVersionId(),
                cut == null ? null : cut.versionId());

        String elementVersionId = version.elementVersionId();
        if (blank(elementVersionId) && cut != null) {
            elementVersionId = annotationRepository.findLatestElementVersion(cut.versionId()).orElse(null);
        }
        String relationVersionId = version.relationVersionId();
        if (blank(relationVersionId) && !blank(elementVersionId)) {
            relationVersionId = annotationRepository.findLatestRelationVersion(elementVersionId).orElse(null);
        }
        Diagram diagram = blank(version.diagramId())
                ? null : annotationRepository.findDiagram(version.diagramId()).orElse(null);
        if (diagram == null && !blank(relationVersionId)) {
            diagram = annotationRepository.findDiagramByRelationVersion(relationVersionId).orElse(null);
        }
        String diagramId = firstNonBlank(version.diagramId(),
                diagram == null ? null : diagram.diagramId());

        if (same(version.cutVersionId(), cutVersionId)
                && same(version.elementVersionId(), elementVersionId)
                && same(version.relationVersionId(), relationVersionId)
                && same(version.diagramId(), diagramId)) {
            return version;
        }
        return new FinalVersion(
                version.finalVersionId(),
                version.taskId(),
                version.documentId(),
                version.roundId(),
                version.versionType(),
                cutVersionId,
                elementVersionId,
                relationVersionId,
                diagramId,
                version.guideVersion(),
                version.confirmedBy(),
                version.confirmedAt(),
                version.status());
    }

    private boolean same(String left, String right) {
        return left == null ? right == null : left.equals(right);
    }

    /**
     * 读取最终版本对应的真实提交记录：优先使用最终轮次，回退到结构化/切分轮次。
     */
    private List<Submission> submissions(FinalVersion version, AnnotationTask task) {
        if (version == null) {
            return List.of();
        }
        if (!blank(version.roundId())) {
            List<Submission> byRound = annotationRepository.findSubmissionsByRound(version.roundId(), null);
            if (byRound != null && !byRound.isEmpty()) {
                return byRound;
            }
        }
        String documentId = firstNonBlank(version.documentId(),
                task.documentIds() == null || task.documentIds().isEmpty()
                        ? null : task.documentIds().get(0));
        if (blank(documentId)) {
            return List.of();
        }
        for (RoundType round : List.of(RoundType.STRUCTURED, RoundType.CUTTING)) {
            List<Submission> found = annotationRepository.findSubmissions(
                    task.taskId(), documentId, round, null);
            if (found != null && !found.isEmpty()) {
                return found;
            }
        }
        return List.of();
    }

    private List<ExportRule.Annotator> annotators(List<String> annotatorIds) {
        List<ExportRule.Annotator> result = new ArrayList<>();
        if (annotatorIds == null) {
            return result;
        }
        for (String annotatorId : annotatorIds) {
            if (blank(annotatorId)) {
                continue;
            }
            result.add(annotator(annotatorId));
        }
        return result;
    }

    private ExportRule.Annotator annotator(String accountId) {
        if (blank(accountId)) {
            return null;
        }
        String id = accountId.trim();
        String name = accountRepository.findById(id).map(Account::name).orElse(null);
        return new ExportRule.Annotator(id, name);
    }

    private List<String> resolveAnnotators(ExportRule.ImportPreview preview, List<String> warnings) {
        List<String> result = new ArrayList<>();
        List<String> ids = preview.annotatorIds() == null ? List.of() : preview.annotatorIds();
        List<String> names = preview.annotatorNames() == null ? List.of() : preview.annotatorNames();
        for (int index = 0; index < ids.size(); index++) {
            String id = ids.get(index);
            if (blank(id)) {
                continue;
            }
            String trimmed = id.trim();
            if (!result.contains(trimmed)) {
                result.add(trimmed);
            }
            if (accountRepository.findById(trimmed).isEmpty()) {
                String name = index < names.size() ? names.get(index) : null;
                warnings.add("标注员 " + display(name, trimmed) + " 未找到对应账号，已保留标识");
            }
        }
        return result;
    }

    private ExportRule.ImportPreview withWarnings(
            ExportRule.ImportPreview preview, List<String> extraWarnings) {
        List<String> warnings = new ArrayList<>(
                preview.warnings() == null ? List.of() : preview.warnings());
        for (String warning : extraWarnings) {
            if (warning != null && !warning.isBlank() && !warnings.contains(warning)) {
                warnings.add(warning);
            }
        }
        return new ExportRule.ImportPreview(
                preview.taskName(),
                preview.documentCount(),
                preview.submissionCount(),
                preview.errors() == null ? List.of() : preview.errors(),
                preview.taskId(),
                preview.guideVersion(),
                preview.documentId(),
                preview.documentTitle(),
                preview.documentIds() == null ? List.of() : preview.documentIds(),
                preview.annotatorIds() == null ? List.of() : preview.annotatorIds(),
                preview.annotatorNames() == null ? List.of() : preview.annotatorNames(),
                preview.arbiterId(),
                preview.arbiterName(),
                preview.exportedAt(),
                warnings,
                preview.fingerprint());
    }

    private String importDescription(ExportRule.ImportPreview preview) {
        StringBuilder builder = new StringBuilder("由导出文件再导入");
        if (!blank(preview.taskId()) || !blank(preview.taskName())) {
            builder.append("\n源任务：").append(display(preview.taskName(), preview.taskId()));
            if (!blank(preview.taskId()) && !blank(preview.taskName())) {
                builder.append("（").append(preview.taskId()).append("）");
            }
        }
        if (!blank(preview.guideVersion())) {
            builder.append("\n指南版本：").append(preview.guideVersion());
        }
        if (!blank(preview.documentTitle()) || !blank(preview.documentId())) {
            builder.append("\n文书：").append(display(preview.documentTitle(), preview.documentId()));
        }
        List<String> ids = preview.annotatorIds() == null ? List.of() : preview.annotatorIds();
        List<String> names = preview.annotatorNames() == null ? List.of() : preview.annotatorNames();
        if (!ids.isEmpty() || !names.isEmpty()) {
            builder.append("\n标注员：");
            int size = Math.max(ids.size(), names.size());
            for (int index = 0; index < size; index++) {
                if (index > 0) {
                    builder.append("、");
                }
                String id = index < ids.size() ? ids.get(index) : null;
                String name = index < names.size() ? names.get(index) : null;
                builder.append(display(name, id));
            }
        }
        if (!blank(preview.arbiterId()) || !blank(preview.arbiterName())) {
            builder.append("\n裁定员：").append(display(preview.arbiterName(), preview.arbiterId()));
        }
        if (!blank(preview.exportedAt())) {
            builder.append("\n导出时间：").append(preview.exportedAt());
        }
        return builder.toString();
    }


    private String zipFileName(String fileName) {
        String base = blank(fileName) ? "导出包" : fileName.trim();
        String lower = base.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".zip")) {
            return base;
        }
        int dot = base.lastIndexOf('.');
        if (dot > 0 && base.length() - dot <= 6) {
            base = base.substring(0, dot);
        }
        return base + ".zip";
    }

    private String display(String name, String fallback) {
        if (!blank(name)) {
            return name.trim();
        }
        return blank(fallback) ? "未知" : fallback.trim();
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (!blank(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private AuthAttempt authenticate(String credential) {
        LoginUser user = sessionRepository.findByCredential(credential).orElse(null);
        if (user == null) {
            return new AuthAttempt(null, "登录已失效，请重新登录");
        }
        Account account = accountRepository.findById(user.accountId()).orElse(null);
        if (account == null) {
            return new AuthAttempt(null, "账号不存在");
        }
        if (!identityRule.isEnabled(account)) {
            return new AuthAttempt(null, "账号已停用，请联系管理员");
        }
        if (user.identity() != IdentityType.TASK_MANAGER
                || !identityRule.hasRole(account, IdentityType.TASK_MANAGER)) {
            return new AuthAttempt(null, EXPORT_FORBIDDEN);
        }
        return new AuthAttempt(user, null);
    }

    private Optional<FinalVersion> findFinalVersion(AnnotationTask task) {
        if (task.documentIds() == null || task.documentIds().isEmpty()) {
            return Optional.empty();
        }
        String documentId = task.documentIds().get(0);
        Optional<FinalVersion> version = adjudicationRepository.findFinalVersion(
                task.taskId(), documentId, VersionType.FINAL);
        if (version.isEmpty()) {
            version = adjudicationRepository.findFinalVersion(task.taskId(), documentId);
        }
        return version;
    }

    private record AuthAttempt(LoginUser user, String error) {
    }
}
