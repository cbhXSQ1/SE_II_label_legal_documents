package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Draft;
import com.seii.legal.data.entity.ExportFile;
import com.seii.legal.data.entity.ExportRecord;
import com.seii.legal.data.entity.ImportPreviewRecord;
import com.seii.legal.data.entity.Notification;
import com.seii.legal.data.entity.TaskChangeLog;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.ExportRepository;
import com.seii.legal.data.repository.NotificationRepository;
import com.seii.legal.data.repository.TaskRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "LEGAL_TEST_JDBC_URL", matches = ".+")
class TaskExportWorkflowTest {
    private final JdbcTemplate jdbc = new JdbcTemplate(MysqlTestSchema.source());
    private final TaskRepository tasks = new JdbcTaskRepository(jdbc);
    private final AnnotationRepository annotations = new JdbcAnnotationRepository(jdbc);
    private final TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(MysqlTestSchema.source()));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);

    @Test
    void assignmentListsCurrentDraftDiagramAndConfirmedTask() {
        var task = new AnnotationTask(null, SystemType.ANNOTATION, "任务", "说明", NOW, "g", "doc",
                List.of("actor"), "arb", TaskStatus.PUBLISHED, true, "manager", NOW, null);
        String id = tasks.save(task);
        tasks.update(id, task, "manager", NOW);
        tasks.saveAssignment(id, List.of("actor2"), "arb", NOW);
        assertEquals(List.of("actor2"), tasks.findAssignment(id).orElseThrow().annotatorIds());
        assertEquals(1, tasks.findByArbiter("arb", 1, 10).total());
        assertEquals(1, tasks.findByManager("manager", 1, 10).total());
        assertEquals(1, tasks.findByAnnotator("actor2", 1, 10).total());
        assertEquals(0, tasks.findByAnnotator("actor", 1, 10).total());
        assertTrue(tasks.findAll(SystemType.ANNOTATION, 1, 10).records().stream().anyMatch(item -> id.equals(item.taskId())));
        String round = tasks.saveRound(new TaskRound(null, id, "doc", RoundType.CUTTING, 1, "OPEN", NOW, null));
        var draft = new Draft(id, "doc", "actor2", round, "[]", "[]", "[]", "{}", NOW);
        tx.executeWithoutResult(status -> annotations.saveDraft(draft));
        assertEquals(draft, annotations.findDraft(id, "doc", "actor2").orElseThrow());
        String cut = annotations.saveCutVersion(new CutVersion(null, id, "doc", "actor2", RoundType.CUTTING, round, List.of(), List.of(), NOW));
        String elements = annotations.saveElements(cut, List.of());
        String relations = annotations.saveRelations(elements, List.of());
        String diagram = annotations.saveDiagram(new Diagram(null, relations, List.of("node"), List.of(), "{}", 1, "OPEN", "actor2", NOW));
        assertEquals(diagram, annotations.findDiagramByRelationVersion(relations).orElseThrow().diagramId());
        assertEquals(List.of("node"), annotations.findDiagram(diagram).orElseThrow().nodes());
        assertEquals(diagram, annotations.findDiagramByRound(round, "actor2").orElseThrow().diagramId());
        assertEquals(diagram, annotations.findDiagramByRound(round, null).orElseThrow().diagramId());
        assertEquals(diagram, annotations.findDiagramInRound(diagram, round).orElseThrow().diagramId());
        String otherRound = tasks.saveRound(new TaskRound(null, id, "doc2", RoundType.CUTTING, 1, "OPEN", NOW, null));
        assertTrue(annotations.findDiagramInRound(diagram, otherRound).isEmpty());
        assertEquals(elements, annotations.findElementVersionByRelationVersion(relations).orElseThrow());
        tasks.closeRound(round, NOW);
        assertTrue(annotations.findDraft(id, "doc", "actor2").isEmpty());
        assertEquals(draft, annotations.findDraftByRound(round, "actor2").orElseThrow());
        assertThrows(DataConflictException.class, () -> tx.executeWithoutResult(status -> annotations.saveDraft(draft)));
        tasks.updateStatus(id, TaskStatus.CONFIRMED, "arb", NOW);
        tasks.saveChangeLog(new TaskChangeLog(id, "arb", NOW, "确认", TaskStatus.PUBLISHED, TaskStatus.CONFIRMED, null));
        assertEquals(TaskStatus.CONFIRMED, tasks.findById(id).orElseThrow().status());
        assertThrows(DataConflictException.class, () -> tasks.update(id, task, "manager", NOW));
    }

    @Test
    void arbiterAndAnnotatorQueriesHideDraftAndWithdrawnTasks() {
        String suffix = java.util.UUID.randomUUID().toString();
        String arbiter = "arb-" + suffix;
        String annotator = "ann-" + suffix;
        String manager = "mgr-" + suffix;
        AnnotationTask draft = new AnnotationTask(null, SystemType.ANNOTATION,
                "隐藏草稿-" + suffix, "说明-" + suffix, NOW, "g", "doc-" + suffix,
                List.of(annotator), arbiter, TaskStatus.DRAFT, true, manager, null, null);
        String draftId = tasks.save(draft);
        AnnotationTask withdrawn = new AnnotationTask(null, SystemType.ANNOTATION,
                "隐藏撤回-" + suffix, "说明-" + suffix, NOW, "g", "doc-" + suffix,
                List.of(annotator), arbiter, TaskStatus.WITHDRAWN, true, manager, null, "撤回原因");
        String withdrawnId = tasks.save(withdrawn);
        AnnotationTask published = new AnnotationTask(null, SystemType.ANNOTATION,
                "可见任务-" + suffix, "说明-" + suffix, NOW, "g", "doc-" + suffix,
                List.of(annotator), arbiter, TaskStatus.PUBLISHED, true, manager, NOW, null);
        String publishedId = tasks.save(published);

        assertEquals(1, tasks.findByArbiter(arbiter, 1, 10).total());
        assertEquals(publishedId, tasks.findByArbiter(arbiter, 1, 10).records().get(0).taskId());
        assertEquals(1, tasks.findByArbiter(arbiter, suffix, 1, 10).total());
        assertEquals(1, tasks.findByAnnotator(annotator, 1, 10).total());
        assertEquals(publishedId, tasks.findByAnnotator(annotator, 1, 10).records().get(0).taskId());
        assertEquals(1, tasks.findByAnnotator(annotator, suffix, 1, 10).total());
        assertEquals(3, tasks.findByManager(manager, 1, 10).total());
        assertEquals(3, tasks.findAll(SystemType.ANNOTATION, suffix, 1, 10).total());
        assertTrue(tasks.findAll(SystemType.ANNOTATION, suffix, 1, 10).records().stream()
                .anyMatch(item -> withdrawnId.equals(item.taskId()) || draftId.equals(item.taskId())));
    }

    @Test
    void exportReplayReturnsOneDownloadableFileAndPreviewCanBeReplaced() {
        ExportRepository exports = new JdbcExportRepository(jdbc);
        ExportRecord record = new ExportRecord(null, "manager", NOW, "export-task", "g", "导出.json", "json",
                "标注数据", "JSON", "PNG", null);
        String id = exports.saveRecord(record, "request");
        assertEquals(id, exports.saveRecord(record, "request"));
        var file = new ExportFile(null, id, "导出.json", "json", new byte[]{0, -1}, NOW);
        String fileId = tx.execute(status -> exports.saveFile(file, id));
        assertEquals(fileId, tx.execute(status -> exports.saveFile(file, id)));
        assertArrayEquals(file.content(), new JdbcFileRepository(jdbc).find(fileId).orElseThrow().content());
        assertEquals(1, exports.findRecords("export-task").size());
        var saved = exports.findRecords("export-task").get(0);
        assertEquals("标注数据", saved.contentType());
        assertEquals("JSON", saved.dataFormat());
        assertEquals("PNG", saved.diagramFormat());
        assertEquals(fileId, saved.fileId());
        var preview = new ImportPreviewRecord(null, "draft-task", fileId, "g", "{}", NOW);
        exports.saveImportPreview(preview);
        String latest = exports.saveImportPreview(preview);
        assertEquals(latest,exports.findImportPreview("draft-task").orElseThrow().importId());
        var collision = new ImportPreviewRecord(latest, "other-task", fileId, "other", "wrong", NOW);
        assertThrows(DataConflictException.class, () -> exports.saveImportPreview(collision));
        assertTrue(exports.findImportPreview("other-task").isEmpty());
        assertEquals("g", exports.findImportPreview("draft-task").orElseThrow().guideVersion());
        exports.deleteImportPreview("draft-task");
        assertTrue(exports.findImportPreview("draft-task").isEmpty());
    }

    @Test
    void notificationFiltersRecipientAndReadStateBeforePagination() {
        NotificationRepository inbox = new JdbcNotificationRepository(jdbc);
        String first = inbox.save(new Notification(null, "me", "旧", "TASK", NOW, false));
        String next = inbox.save(new Notification(null, "me", "新", "TASK", NOW.plusSeconds(1), false));
        inbox.save(new Notification(null, "other", "其它", "TASK", NOW, false));
        assertEquals(next, inbox.find("me", null, 1, 1).records().get(0).notificationId());
        assertEquals(2, inbox.find("me", false, 2, 1).total());
        inbox.markRead(first);
        assertEquals(first, inbox.find("me", true, 1, 1).records().get(0).notificationId());
        assertEquals(1, inbox.find("me", false, 1, 5).total());
    }
}
