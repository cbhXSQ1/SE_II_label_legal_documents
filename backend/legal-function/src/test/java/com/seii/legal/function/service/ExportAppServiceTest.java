package com.seii.legal.function.service;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.DiagramReview;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.ExpertQuestion;
import com.seii.legal.data.entity.ExpertReply;
import com.seii.legal.data.entity.ExportFile;
import com.seii.legal.data.entity.ExportRecord;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.GuideCatalog;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.ImportPreviewRecord;
import com.seii.legal.data.entity.ReadingRecord;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskAssignment;
import com.seii.legal.data.entity.TaskChangeLog;
import com.seii.legal.data.entity.TaskProgress;
import com.seii.legal.data.entity.TaskRound;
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
import com.seii.legal.function.dto.export.ImportCommand;
import com.seii.legal.function.dto.export.ImportResult;
import com.seii.legal.function.support.RoundPolicy;
import com.seii.legal.rule.export.ExportRule;
import com.seii.legal.rule.identity.IdentityRule;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExportAppServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 10, 0);

    private final FakeSessionRepository sessions = new FakeSessionRepository();
    private final FakeAccountRepository accounts = new FakeAccountRepository();
    private final FakeIdentityRule identities = new FakeIdentityRule();
    private final FakeTaskRepository tasks = new FakeTaskRepository();
    private final FakeExportRepository exports = new FakeExportRepository();
    private final FakeFileRepository files = new FakeFileRepository();
    private final FakeAdjudicationRepository adjudications = new FakeAdjudicationRepository();
    private final FakeAnnotationRepository annotations = new FakeAnnotationRepository();
    private final FakeDocumentRepository documents = new FakeDocumentRepository();
    private final FakeGuideRepository guides = new FakeGuideRepository();
    private final FakeExportRule rule = new FakeExportRule();
    private final RoundPolicy roundPolicy = new RoundPolicy();
    private final TaskLifecycleService lifecycle = new TaskLifecycleService(tasks, roundPolicy);
    private final ExportAppService service = new ExportAppService(
            sessions, accounts, identities, tasks, exports, files, adjudications, annotations,
            documents, guides, rule, lifecycle);

    @BeforeEach
    void seedImportedDocument() {
        documents.documents.put("doc1", new Document("doc1", "判决书", "（2026）京01民初1号",
                "判决书", "", null, "u-mgr", NOW, null, SystemType.ANNOTATION, null, null));
        documents.documents.put("d1", new Document("d1", "判决书", "（2026）京01民初2号",
                "判决书", "", null, "u-mgr", NOW, null, SystemType.ANNOTATION, null, null));
    }

    @Test
    void exportableTasksFiltersConfirmedTasksOfManager() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.CONFIRMED, "d1");
        task("t2", "u-mgr", TaskStatus.PUBLISHED, "d1");
        task("t3", "u-other", TaskStatus.CONFIRMED, "d1");
        task("t4", "u-mgr", TaskStatus.CONFIRMED, "d1");
        adjudications.finalVersions.put("t1|d1", finalVersion("t1", "d1"));

        AppResult<ExportTaskListView> result = service.exportableTasks("cred");

        assertTrue(result.success());
        assertEquals(1, result.data().tasks().size());
        assertEquals("t1", result.data().tasks().get(0).id());
        assertEquals(2, result.data().tasks().get(0).annotatorCount());
        assertEquals("2026-11-28 10:00:00", result.data().tasks().get(0).confirmedAt());
        assertEquals("u-mgr", tasks.lastManagerId);
    }

    @Test
    void exportableTasksRejectsAnnotator() {
        login("u-ann", IdentityType.ANNOTATOR);

        AppResult<ExportTaskListView> result = service.exportableTasks("cred");

        assertFalse(result.success());
        assertEquals("只有任务管理者可以导出", result.message());
    }

    @Test
    void createSavesRecordAndFile() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.CONFIRMED, "d1");
        adjudications.finalVersions.put("t1|d1", finalVersion("t1", "d1"));

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "标注数据", "JSON", "PNG", "out.zip", "req-1"));

        assertTrue(result.success());
        assertEquals("exp-1", result.data().exportId());
        assertEquals("/app/file/file-1", result.data().downloadUrl());
        assertEquals("out.zip", result.data().fileName());
        assertNotNull(exports.lastRecord);
        assertEquals("out.zip", exports.lastRecord.fileName());
        assertEquals("ZIP", exports.lastRecord.format());
        assertEquals("application/zip", exports.lastRecord.contentType());
        assertEquals("JSON", exports.lastRecord.dataFormat());
        assertEquals("PNG", exports.lastRecord.diagramFormat());
        assertEquals("file-1", exports.lastRecord.fileId());
        assertEquals("req-1", exports.lastRequestId);
        assertNotNull(exports.lastFile);
        assertEquals("exp-1", exports.lastFile.exportId());
        assertEquals("file-1", exports.lastFile.fileId());
        assertEquals("out.zip", files.lastSaved.fileName());
        assertEquals("ZIP", files.lastSaved.format());
        assertEquals("EXPORT", files.lastSaved.type());
        assertNotNull(files.lastSaved.content());
        assertTrue(files.lastSaved.content().length > 4);
        assertEquals('P', files.lastSaved.content()[0]);
        assertEquals('K', files.lastSaved.content()[1]);
        assertEquals(1, files.saveCalls);
        assertEquals(1, rule.assembleCalls);
        assertEquals(1, rule.packageCalls);
        assertEquals(0, rule.toJsonCalls);
        assertEquals(0, rule.toExcelCalls);
    }

    @Test
    void createNormalizesFileNameToZip() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.CONFIRMED, "d1");
        adjudications.finalVersions.put("t1|d1", finalVersion("t1", "d1"));

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "两者", "Excel", "PNG", "out.xlsx", "req-7"));

        assertTrue(result.success());
        assertEquals("out.zip", result.data().fileName());
        assertEquals("out.zip", files.lastSaved.fileName());
        assertEquals("ZIP", exports.lastRecord.format());
        assertEquals("Excel", exports.lastRecord.dataFormat());
    }

    @Test
    void createPassesRealAnnotationDataToPackage() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.CONFIRMED, "d1");
        adjudications.finalVersions.put("t1|d1", finalVersion("t1", "d1"));
        annotations.submissionsByRound.put("r1", List.of(new Submission(
                "s1", "t1", "d1", RoundType.STRUCTURED, "r1", "a1", NOW, "v1",
                "{}", SubmissionStatus.SUBMITTED, null)));
        annotations.cutVersions.put("c1", new CutVersion(
                "c1", "t1", "d1", "a1", RoundType.STRUCTURED, "r1",
                List.of("10"), List.of("p1"), NOW));
        annotations.elements.put("e1", List.of(new Element(
                "elem1", "c1", "e1", "p1", "PROPOSITION", "主张", 1, 10, 20, true, null, "内容")));
        annotations.relations.put("rel1", List.of(new Relation(
                "rel-1", "rel1", "1", "SUPPORT", List.of("elem1"), "正向", "expr", 1)));
        annotations.diagrams.put("dg1", new Diagram(
                "dg1", "rel1", List.of("n1"), List.of("e1"), "{}", 1, "APPROVED", "a1", NOW));

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "两者", "Both", "PNG", "out.zip", "req-data"));

        assertTrue(result.success());
        ExportRule.ExportPackageContext context = rule.lastContext;
        assertNotNull(context);
        assertEquals(1, context.submissions().size());
        assertEquals("s1", context.submissions().get(0).submissionId());
        assertNotNull(context.cutVersion());
        assertEquals("c1", context.cutVersion().versionId());
        assertEquals(1, context.elements().size());
        assertEquals("elem1", context.elements().get(0).elementId());
        assertEquals(1, context.relations().size());
        assertEquals("rel-1", context.relations().get(0).relationId());
        assertNotNull(context.diagram());
        assertEquals("dg1", context.diagram().diagramId());
    }

    @Test
    void createFillsMissingVersionIdsFromRepositories() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.CONFIRMED, "d1");
        adjudications.finalVersions.put("t1|d1", new FinalVersion(
                "fv-t1", "t1", "d1", "r1", VersionType.FINAL, null, null, null, null,
                "v1", "u-arb", NOW, "CONFIRMED"));
        annotations.cutVersions.put("c1", new CutVersion(
                "c1", "t1", "d1", "a1", RoundType.STRUCTURED, "r1",
                List.of("10"), List.of("p1"), NOW));
        annotations.elements.put("e1", List.of(new Element(
                "elem1", "c1", "e1", "p1", "PROPOSITION", "主张", 1, 10, 20, true, null, "内容")));
        annotations.relations.put("rel1", List.of(new Relation(
                "rel-1", "rel1", "1", "SUPPORT", List.of("elem1"), "正向", "expr", 1)));
        annotations.diagrams.put("dg1", new Diagram(
                "dg1", "rel1", List.of("n1"), List.of("e1"), "{}", 1, "APPROVED", "a1", NOW));

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "标注数据", "JSON", "PNG", "out.zip", "req-fallback"));

        assertTrue(result.success());
        ExportRule.ExportPackageContext context = rule.lastContext;
        assertNotNull(context);
        assertEquals("c1", context.version().cutVersionId());
        assertEquals("e1", context.version().elementVersionId());
        assertEquals("rel1", context.version().relationVersionId());
        assertEquals("dg1", context.version().diagramId());
    }

    @Test
    void createRejectsMissingRequestId() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.CONFIRMED, "d1");
        adjudications.finalVersions.put("t1|d1", finalVersion("t1", "d1"));

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "标注数据", "JSON", "PNG", "out.zip", " "));

        assertFalse(result.success());
        assertEquals("请求标识不能为空", result.message());
        assertNull(exports.lastRecord);
        assertEquals(0, files.saveCalls);
    }

    @Test
    void createExcelStillProducesZipPackage() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.CONFIRMED, "d1");
        adjudications.finalVersions.put("t1|d1", finalVersion("t1", "d1"));

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "两者", "Excel", "PNG", "out.xlsx", "req-2"));

        assertTrue(result.success());
        assertEquals(1, rule.packageCalls);
        assertEquals(0, rule.toExcelCalls);
        assertEquals(0, rule.toJsonCalls);
        assertEquals("Excel", exports.lastRecord.dataFormat());
    }

    @Test
    void createRejectsDuplicateFileName() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.CONFIRMED, "d1");
        adjudications.finalVersions.put("t1|d1", finalVersion("t1", "d1"));
        exports.records = List.of(new ExportRecord("e1", "u-mgr", NOW, "t1", "v1", "out.zip", "JSON",
                "标注数据", "JSON", "PNG", "file-old"));

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "标注数据", "JSON", "PNG", "out.zip", "req-3"));

        assertFalse(result.success());
        assertEquals("文件名已经存在", result.message());
        assertNull(exports.lastRecord);
    }

    @Test
    void createRejectsUnconfirmedTask() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.STRUCTURED_PENDING, "d1");

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "标注数据", "JSON", "PNG", "out.zip", "req-4"));

        assertFalse(result.success());
        assertEquals("请先确认最终版本", result.message());
    }

    @Test
    void createRejectsMissingFinalVersion() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-mgr", TaskStatus.CONFIRMED, "d1");

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "标注数据", "JSON", "PNG", "out.zip", "req-5"));

        assertFalse(result.success());
        assertEquals("最终版本不存在", result.message());
    }

    @Test
    void createRejectsOtherManagersTask() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        task("t1", "u-other", TaskStatus.CONFIRMED, "d1");

        AppResult<ExportResult> result = service.create("cred",
                new ExportCommand("t1", "标注数据", "JSON", "PNG", "out.zip", "req-6"));

        assertFalse(result.success());
        assertEquals("只能导出自己创建的任务", result.message());
    }

    @Test
    void importRejectsAlreadyImportedPackage() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        files.files.put("f1", storedFile("f1"));
        rule.preview = preview("fp-1");
        exports.fingerprints.add("fp-1");

        AppResult<ImportResult> result = service.importFile("cred", new ImportCommand("f1"));

        assertFalse(result.success());
        assertEquals("该导出包已经导入过", result.message());
        assertEquals(0, tasks.saveCalls);
        assertNull(tasks.lastSaved);
    }

    @Test
    void importClaimsFingerprintAndBindsCreatedTask() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        files.files.put("f1", storedFile("f1"));
        rule.preview = preview("fp-2");

        AppResult<ImportResult> result = service.importFile("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        assertTrue(exports.fingerprints.contains("fp-2"));
        assertEquals("t-import", exports.boundTaskIds.get("fp-2"));
        assertEquals(1, tasks.saveCalls);
    }

    @Test
    void importRejectsPackageWithoutFingerprint() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        files.files.put("f1", storedFile("f1"));
        rule.preview = new ExportRule.ImportPreview("导入任务", 1, 1, List.of());

        AppResult<ImportResult> result = service.importFile("cred", new ImportCommand("f1"));

        assertFalse(result.success());
        assertTrue(result.message().contains("去重标识"));
        assertEquals(0, tasks.saveCalls);
    }

    @Test
    void importSavesNewDraftWhenAllRowsValid() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        files.files.put("f1", storedFile("f1"));
        rule.preview = preview("fp-valid");

        AppResult<ImportResult> result = service.importFile("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        assertNotNull(result.data().taskId());
        assertEquals("导入任务", result.data().preview().taskName());
        assertEquals("导入任务（导入）", result.data().taskName());
        AnnotationTask draft = tasks.lastSaved;
        assertNotNull(draft);
        assertEquals("导入任务（导入）", draft.name());
        assertEquals(SystemType.ANNOTATION, draft.system());
        assertEquals(TaskStatus.DRAFT, draft.status());
        assertEquals("u-mgr", draft.publisherId());
        assertEquals(1, tasks.saveCalls);
        // 导入草稿同样进入统一轮次模型：每篇文书各开首轮。
        assertEquals(1, tasks.rounds.size());
        TaskRound round = tasks.rounds.values().iterator().next();
        assertEquals("doc1", round.documentId());
        assertEquals(RoundType.CUTTING, round.type());
        assertEquals(1, round.sequence());
        assertNull(round.closedAt());
    }

    @Test
    void importPreservesManifestMetadataAndReportsWarnings() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        files.files.put("f1", storedFile("f1"));
        guides.versions.add(new GuideVersion("v1.2", "课程组", NOW, "admin", "ACTIVE",
                List.of(), List.of(), List.of(), GuideCatalog.diagramRules(), null));
        rule.preview = new ExportRule.ImportPreview(
                "期末练习", 1, 1, List.of(),
                "t1", "v1.1", "d1", "判决书",
                List.of("d1"), List.of("a1"), List.of("张三"), "u-arb", "李四",
                "2026-11-28T10:00:00", List.of(), "fp-meta");

        AppResult<ImportResult> result = service.importFile("cred", new ImportCommand("f1"));

        assertTrue(result.success());
        assertFalse(result.data().guideVersionAvailable());
        AnnotationTask draft = tasks.lastSaved;
        assertNotNull(draft);
        assertEquals("期末练习（导入）", draft.name());
        assertEquals("v1.1", draft.guideVersion());
        assertEquals(List.of("d1"), draft.documentIds());
        assertEquals(List.of("a1"), draft.annotatorIds());
        assertEquals("u-arb", draft.arbiterId());
        assertTrue(draft.description().contains("判决书"));
        assertTrue(draft.description().contains("张三"));
        assertTrue(result.data().preview().warnings().stream()
                .anyMatch(warning -> warning.contains("尚未导入指南版本 v1.1")));
        assertTrue(result.data().preview().warnings().stream()
                .anyMatch(warning -> warning.contains("未找到对应账号")));
    }

    @Test
    void importDoesNotSaveWhenAnyRowInvalid() {
        login("u-mgr", IdentityType.TASK_MANAGER);
        files.files.put("f1", storedFile("f1"));
        rule.preview = new ExportRule.ImportPreview("导入任务", 2, 1, List.of("第2行缺少文书"));

        AppResult<ImportResult> result = service.importFile("cred", new ImportCommand("f1"));

        assertFalse(result.success());
        assertTrue(result.message().contains("第2行缺少文书"));
        assertEquals(0, tasks.saveCalls);
        assertNull(tasks.lastSaved);
    }

    @Test
    void importRejectsMissingFile() {
        login("u-mgr", IdentityType.TASK_MANAGER);

        AppResult<ImportResult> result = service.importFile("cred", new ImportCommand("missing"));

        assertFalse(result.success());
        assertEquals("文件不存在", result.message());
    }

    @Test
    void importRejectsNonManager() {
        login("u-ann", IdentityType.ANNOTATOR);

        AppResult<ImportResult> result = service.importFile("cred", new ImportCommand("f1"));

        assertFalse(result.success());
        assertEquals("只有任务管理者可以导出", result.message());
    }

    private void login(String accountId, IdentityType identity) {
        sessions.users.put("cred", new LoginUser(accountId, SystemType.ANNOTATION, identity,
                "cred", NOW.plusHours(1)));
        accounts.accounts.put(accountId, new Account(accountId, accountId, "pw", accountId, "课程组",
                AccountStatus.ENABLED, List.of(new Role(identity.name(), identity.name(), SystemType.ANNOTATION))));
        identities.roles = Set.of(identity);
    }

    private void task(String taskId, String publisherId, TaskStatus status, String documentId) {
        tasks.tasks.put(taskId, new AnnotationTask(taskId, SystemType.ANNOTATION, "任务" + taskId, "说明",
                NOW.plusDays(1), "v1", List.of(documentId), List.of("a1", "a2"), "u-arb",
                status, true, publisherId, NOW.minusDays(1), null));
    }

    private static FinalVersion finalVersion(String taskId, String documentId) {
        return new FinalVersion("fv-" + taskId, taskId, documentId, "r1", VersionType.FINAL,
                "c1", "e1", "rel1", "dg1", "v1", "u-arb", NOW, "CONFIRMED");
    }

    private static StoredFile storedFile(String fileId) {
        return new StoredFile(fileId, "import.zip", "ZIP", new byte[]{1, 2, 3}, "u-mgr", NOW, "EXPORT", null);
    }

    private static ExportRule.ImportPreview preview(String fingerprint) {
        return new ExportRule.ImportPreview("导入任务", 1, 1, List.of(),
                "t1", "v1.2", "doc1", "判决书", List.of("doc1"),
                List.of("a1"), List.of("张三"), null, null,
                "2026-12-01T10:00:00", List.of(), fingerprint);
    }

    private static final class FakeSessionRepository implements SessionRepository {
        private final Map<String, LoginUser> users = new HashMap<>();

        @Override
        public String save(LoginUser user) {
            users.put(user.credential(), user);
            return user.credential();
        }

        @Override
        public Optional<LoginUser> findByCredential(String credential) {
            return Optional.ofNullable(users.get(credential));
        }

        @Override
        public void delete(String credential) {
            users.remove(credential);
        }
    }

    private static final class FakeAccountRepository implements AccountRepository {
        private final Map<String, Account> accounts = new HashMap<>();

        @Override
        public Optional<Account> findById(String accountId) {
            return Optional.ofNullable(accounts.get(accountId));
        }

        @Override
        public Optional<Account> findByAccount(String account) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<Account> search(String keyword, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<Account> search(String keyword, IdentityType identity, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String save(Account account) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateStatus(String accountId, AccountStatus status, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Role> findRoles(String accountId) {
            return accounts.get(accountId).roles();
        }

        @Override
        public void saveRoles(String accountId, List<Role> roles, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveChangeLog(com.seii.legal.data.entity.AccountChangeLog log) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeIdentityRule implements IdentityRule {
        private Set<IdentityType> roles = Set.of();

        @Override
        public boolean hasRole(Account account, IdentityType identity) {
            return roles.contains(identity);
        }

        @Override
        public DataScope resolveScope(LoginUser user, String taskId, String classId) {
            return DataScope.OWN_TASKS;
        }

        @Override
        public boolean isEnabled(Account account) {
            return account.status() == AccountStatus.ENABLED;
        }

        @Override
        public List<IdentityOption> availableIdentities(Account account) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeTaskRepository implements TaskRepository {
        private final Map<String, AnnotationTask> tasks = new HashMap<>();
        private final Map<String, TaskRound> rounds = new HashMap<>();
        private AnnotationTask lastSaved;
        private String lastManagerId;
        private int saveCalls;

        @Override
        public String save(AnnotationTask task) {
            saveCalls++;
            lastSaved = task;
            String id = "t-import";
            tasks.put(id, new AnnotationTask(id, task.system(), task.name(), task.description(),
                    task.deadline(), task.guideVersion(), task.documentIds(), task.annotatorIds(),
                    task.arbiterId(), task.status(), task.draftAllowed(), task.publisherId(),
                    task.publishedAt(), task.withdrawReason()));
            return id;
        }

        @Override
        public Optional<AnnotationTask> findById(String taskId) {
            return Optional.ofNullable(tasks.get(taskId));
        }

        @Override
        public PageResult<AnnotationTask> findByManager(String managerId, int page, int size) {
            lastManagerId = managerId;
            return new PageResult<>(new ArrayList<>(tasks.values()), tasks.size(), page, size);
        }

        @Override
        public void update(String taskId, AnnotationTask changes, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateStatus(String taskId, TaskStatus status, String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveAssignment(String taskId, List<String> annotatorIds, String arbiterId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<TaskAssignment> findAssignment(String taskId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveRound(TaskRound round) {
            String id = round.roundId() != null ? round.roundId() : "r" + (rounds.size() + 1);
            rounds.put(id, new TaskRound(id, round.taskId(), round.documentId(), round.type(),
                    round.sequence(), round.status(), round.openedAt(), round.closedAt()));
            return id;
        }

        @Override
        public Optional<TaskRound> findRound(String roundId) {
            return Optional.ofNullable(rounds.get(roundId));
        }

        @Override
        public Optional<TaskRound> findCurrentRound(String taskId, String documentId, RoundType type) {
            return rounds.values().stream()
                    .filter(round -> round.taskId().equals(taskId))
                    .filter(round -> round.documentId().equals(documentId))
                    .filter(round -> type == null || round.type() == type)
                    .filter(round -> round.closedAt() == null)
                    .findFirst();
        }

        @Override
        public List<TaskRound> findRounds(String taskId, String documentId) {
            return rounds.values().stream()
                    .filter(round -> round.taskId().equals(taskId))
                    .filter(round -> round.documentId().equals(documentId))
                    .sorted((left, right) -> Integer.compare(left.sequence(), right.sequence()))
                    .toList();
        }

        @Override
        public void closeRound(String roundId, LocalDateTime time) {
            TaskRound round = rounds.get(roundId);
            if (round != null) {
                rounds.put(roundId, new TaskRound(round.roundId(), round.taskId(),
                        round.documentId(), round.type(), round.sequence(), "CLOSED",
                        round.openedAt(), time));
            }
        }

        @Override
        public PageResult<AnnotationTask> findByArbiter(String arbiterId, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<AnnotationTask> findByAnnotator(String annotatorId, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<AnnotationTask> findAll(SystemType system, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskProgress findProgress(String taskId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveChangeLog(TaskChangeLog log) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeExportRepository implements ExportRepository {
        private final Set<String> fingerprints = new HashSet<>();
        private final Map<String, String> boundTaskIds = new HashMap<>();
        private List<ExportRecord> records = List.of();
        private ExportRecord lastRecord;
        private ExportFile lastFile;
        private String lastRequestId;

        @Override
        public String saveRecord(ExportRecord record, String requestId) {
            lastRecord = record;
            lastRequestId = requestId;
            return "exp-1";
        }

        @Override
        public String saveFile(ExportFile file, String exportId) {
            lastFile = file;
            return "file-1";
        }

        @Override
        public List<ExportRecord> findRecords(String taskId) {
            return records;
        }

        @Override
        public String saveImportPreview(ImportPreviewRecord preview) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ImportPreviewRecord> findImportPreview(String taskId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteImportPreview(String taskId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean importFingerprintExists(String fingerprint) {
            return fingerprints.contains(fingerprint);
        }

        @Override
        public boolean claimImportFingerprint(
                String fingerprint, String importerId, String sourceFileId, java.time.LocalDateTime time) {
            return fingerprints.add(fingerprint);
        }

        @Override
        public void bindImportFingerprint(String fingerprint, String taskId) {
            if (!fingerprints.contains(fingerprint)) {
                throw new IllegalStateException("fingerprint not claimed");
            }
            boundTaskIds.put(fingerprint, taskId);
        }
    }

    private static final class FakeFileRepository implements FileRepository {
        private final Map<String, StoredFile> files = new HashMap<>();
        private StoredFile lastSaved;
        private int saveCalls;

        @Override
        public String save(String fileName, String format, byte[] content, String uploaderId,
                           LocalDateTime time, String type) {
            saveCalls++;
            lastSaved = new StoredFile("file-1", fileName, format, content, uploaderId, time, type, null);
            files.put("file-1", lastSaved);
            return "file-1";
        }

        @Override
        public Optional<StoredFile> find(String fileId) {
            return Optional.ofNullable(files.get(fileId));
        }

        @Override
        public void delete(String fileId) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeAnnotationRepository implements AnnotationRepository {
        private final Map<String, List<Submission>> submissionsByRound = new HashMap<>();
        private final Map<String, CutVersion> cutVersions = new HashMap<>();
        private final Map<String, List<Element>> elements = new HashMap<>();
        private final Map<String, List<Relation>> relations = new HashMap<>();
        private final Map<String, Diagram> diagrams = new HashMap<>();

        @Override
        public String saveCutVersion(CutVersion version) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CutVersion> findCutVersion(String versionId) {
            return Optional.ofNullable(cutVersions.get(versionId));
        }

        @Override
        public Optional<CutVersion> findCutVersion(
                String taskId, String documentId, String annotatorId, RoundType round) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CutVersion> findCutVersionByRound(String roundId, String annotatorId) {
            return cutVersions.values().stream()
                    .filter(cut -> roundId.equals(cut.roundId()))
                    .findFirst();
        }

        @Override
        public String saveElements(String cutVersionId, List<Element> snapshot) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Element> findElements(String cutVersionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Element> findElementsByVersion(String elementVersionId) {
            return elements.getOrDefault(elementVersionId, List.of());
        }

        @Override
        public Optional<String> findLatestElementVersion(String cutVersionId) {
            return elements.keySet().stream().findFirst();
        }

        @Override
        public String saveRelations(String elementVersionId, List<Relation> snapshot) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Relation> findRelations(String elementVersionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Relation> findRelationsByVersion(String relationVersionId) {
            return relations.getOrDefault(relationVersionId, List.of());
        }

        @Override
        public Optional<String> findLatestRelationVersion(String elementVersionId) {
            return relations.keySet().stream().findFirst();
        }

        @Override
        public String saveDiagram(Diagram diagram) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Diagram> findDiagram(String diagramId) {
            return Optional.ofNullable(diagrams.get(diagramId));
        }

        @Override
        public Optional<Diagram> findDiagramByRelationVersion(String relationVersionId) {
            return diagrams.values().stream()
                    .filter(diagram -> relationVersionId.equals(diagram.relationVersionId()))
                    .findFirst();
        }

        @Override
        public Optional<Diagram> findDiagramByRound(String roundId, String annotatorId) {
            return diagrams.values().stream().findFirst();
        }

        @Override
        public Optional<Diagram> findDiagramInRound(String diagramId, String roundId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Diagram> findAuthoritativeDiagram(String roundId) {
            return Optional.empty();
        }

        @Override
        public void invalidateAuthoritativeDiagrams(String roundId) {
        }

        @Override
        public Optional<String> findElementVersionByRelationVersion(String relationVersionId) {
            return Optional.empty();
        }

        @Override
        public void saveDraft(com.seii.legal.data.entity.Draft draft) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<com.seii.legal.data.entity.Draft> findDraft(
                String taskId, String documentId, String annotatorId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<com.seii.legal.data.entity.Draft> findDraftByRound(
                String roundId, String annotatorId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteDraftByRound(String roundId, String annotatorId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveSubmission(Submission submission, String requestId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Submission> findSubmissions(
                String taskId, String documentId, RoundType round, String annotatorId) {
            return List.of();
        }

        @Override
        public List<Submission> findSubmissionsByRound(String roundId, String annotatorId) {
            return submissionsByRound.getOrDefault(roundId, List.of());
        }

        @Override
        public Optional<Submission> findSubmissionByRequest(String annotatorId, String requestId) {
            return Optional.empty();
        }

        @Override
        public void updateSubmissionStatus(
                String submissionId, SubmissionStatus status, String returnReason, String auditNote) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeAdjudicationRepository implements AdjudicationRepository {
        private final Map<String, FinalVersion> finalVersions = new HashMap<>();

        @Override
        public Optional<FinalVersion> findFinalVersion(String taskId, String documentId) {
            return Optional.ofNullable(finalVersions.get(taskId + "|" + documentId));
        }

        @Override
        public Optional<FinalVersion> findFinalVersion(String taskId, String documentId, VersionType versionType) {
            return findFinalVersion(taskId, documentId);
        }

        @Override
        public Optional<FinalVersion> findFinalVersionByRound(String roundId, VersionType versionType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveDecision(AdjudicationRecord record) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateDecision(AdjudicationRecord record) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<AdjudicationRecord> findDecisions(String taskId, String documentId, RoundType round) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<AdjudicationRecord> findDecisionsByRound(String roundId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteDecisionsByRound(String roundId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveExpertQuestion(ExpertQuestion question) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ExpertQuestion> findExpertQuestion(String questionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<ExpertQuestion> findExpertQuestions(String expertId, com.seii.legal.common.enums.QuestionStatus status,
                                                              int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ExpertQuestion> findExpertQuestionsByTask(
                String taskId, com.seii.legal.common.enums.QuestionStatus status) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ExpertQuestion> findPendingExpertQuestion(String taskId, String conflictId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ExpertQuestion> findPendingExpertQuestionByRound(String roundId, String conflictId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ExpertQuestion> findExpertQuestionsByRound(String roundId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveExpertReply(ExpertReply reply) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ExpertReply> findLatestExpertReply(String questionId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ExpertReply> findExpertReply(String replyId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void updateQuestionStatus(String questionId, com.seii.legal.common.enums.QuestionStatus status) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<DiagramReview> findDiagramReviews(String taskId, String documentId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveDiagramReview(DiagramReview review) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String saveFinalVersion(FinalVersion version) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void confirmTask(String taskId, String confirmerId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeDocumentRepository implements DocumentRepository {
        private final Map<String, Document> documents = new HashMap<>();

        @Override
        public String save(Document document) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Document> findById(String documentId) {
            return Optional.ofNullable(documents.get(documentId));
        }

        @Override
        public Optional<Document> findByCaseNo(String caseNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PageResult<Document> search(String keyword, SystemType system, int page, int size) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveCaseInfo(String documentId, com.seii.legal.data.entity.CaseInfo caseInfo,
                                 boolean autoParsed, boolean manualEdited, String operatorId,
                                 LocalDateTime time) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<com.seii.legal.data.entity.CaseInfo> findCaseInfo(String documentId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveRangeChange(String documentId, String beforeRange, String afterRange,
                                    String operatorId, LocalDateTime time) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeGuideRepository implements GuideRepository {
        private final List<GuideVersion> versions = new ArrayList<>();

        @Override
        public Optional<GuideVersion> findVersion(String version) {
            return versions.stream().filter(item -> item.version().equals(version)).findFirst();
        }

        @Override
        public List<GuideVersion> findAvailable() {
            return versions;
        }

        @Override
        public List<GuideVersion> findAll() {
            return versions;
        }

        @Override
        public String saveVersion(GuideVersion version) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveReference(String objectType, String objectId, String version) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<String> findReference(String objectType, String objectId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveReadingRecord(ReadingRecord record) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ReadingRecord> findReadingRecord(String userId, String version) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeExportRule implements ExportRule {
        private ExportRule.ImportPreview preview = preview("fp-default");
        private ExportRule.ExportPackageContext lastContext;
        private int assembleCalls;
        private int toJsonCalls;
        private int toExcelCalls;
        private int packageCalls;

        @Override
        public String assemble(FinalVersion version, String selection) {
            assembleCalls++;
            return "assembled";
        }

        @Override
        public String toJson(ExportPackageContext context) {
            toJsonCalls++;
            return "{\"data\":true}";
        }

        @Override
        public String toExcel(ExportPackageContext context) {
            toExcelCalls++;
            return "excel";
        }

        @Override
        public boolean fileNameExists(String fileName, List<String> existing) {
            return existing.contains(fileName);
        }

        @Override
        public byte[] toPackage(ExportPackageContext context) {
            packageCalls++;
            lastContext = context;
            return zipBytes();
        }

        @Override
        public ImportPreview parseImport(byte[] file) {
            return preview;
        }

        private static byte[] zipBytes() {
            try (ByteArrayOutputStream output = new ByteArrayOutputStream();
                 ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
                zip.putNextEntry(new ZipEntry("manifest.json"));
                zip.write("{\"formatVersion\":\"1.0\"}".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                zip.finish();
                return output.toByteArray();
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }
    }
}
