package com.seii.legal.data.mysql;

import com.seii.legal.data.entity.GuideCatalog;
import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.ReadingRecord;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.data.repository.GuideRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "LEGAL_TEST_JDBC_URL", matches = ".+")
class GuideFileTest {
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 11, 28, 16, 0, 5, 123456000);
    private static FileRepository files;
    private static GuideRepository guides;
    private static TransactionTemplate transaction;

    @BeforeAll
    static void setup() {
        DataSource source = MysqlTestSchema.source();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        files = new JdbcFileRepository(jdbc);
        guides = new JdbcGuideRepository(jdbc);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
    }

    private static GuideVersion guide(String id, String status, LocalDateTime time, String file) {
        return new GuideVersion(id, "标注", time, "admin", status,
                List.of(new GuideTypeItem("IS", "争议焦点", "非命题"),
                        new GuideTypeItem("Non-O", "其他非论证成分", "非命题")),
                List.of(new GuideTypeItem("SF", "个别事实判断", "事实"),
                        new GuideTypeItem("GM-L", "法律条文", "一般规范")),
                GuideCatalog.relationTypes(),
                GuideCatalog.diagramRules(), file);
    }

    @Test
    void fileRoundTripsMetadataAndBytesAndCanBeDeletedTwice() {
        byte[] bytes = {0, -1, 13, 10};
        String id = files.save("证据.bin", "bin", bytes, "u1", TIME, "DOCUMENT");
        StoredFile file = files.find(id).orElseThrow();
        assertEquals(id, file.fileId());
        assertEquals("证据.bin", file.fileName());
        assertEquals("bin", file.format());
        assertArrayEquals(bytes, file.content());
        assertEquals("u1", file.uploaderId());
        assertEquals(TIME, file.uploadedAt());
        assertEquals("DOCUMENT", file.type());
        files.delete(id);
        files.delete(id);
        assertTrue(files.find(id).isEmpty());
    }

    @Test
    void importedGuidePreservesOriginalFileAndRejectsDuplicateVersion() {
        String file = files.save("原件.txt", "txt", new byte[0], "admin", TIME, "GUIDE");
        GuideVersion original = guide("import-1", "ACTIVE", TIME, file);
        assertEquals("import-1", guides.saveVersion(original));
        var duplicate = assertThrows(DataConflictException.class,
                () -> guides.saveVersion(guide("import-1", "ARCHIVED", TIME.plusHours(1), null)));
        assertEquals("版本号已存在", duplicate.getMessage());
        assertEquals(original, guides.findVersion("import-1").orElseThrow());
        assertThrows(DataConflictException.class, () -> files.delete(file));
        assertArrayEquals(new byte[0], files.find(file).orElseThrow().content());
        assertTrue(guides.findVersion("unknown").isEmpty());
    }

    @Test
    void availableListFiltersStatusAndOrdersByImportTime() {
        guides.saveVersion(guide("list-old", "AVAILABLE", TIME, null));
        guides.saveVersion(guide("list-hidden", "ARCHIVED", TIME.plusHours(2), null));
        guides.saveVersion(guide("list-new", "ACTIVE", TIME.plusHours(1), null));
        assertEquals(List.of("list-new", "list-old"), guides.findAvailable().stream()
                .map(GuideVersion::version).filter(id -> id.startsWith("list-")).toList());
        assertTrue(guides.findVersion("list-hidden").isPresent());
    }

    @Test
    void findAllKeepsArchivedVersionsForHistoricalTasks() {
        guides.saveVersion(guide("all-old", "AVAILABLE", TIME, null));
        guides.saveVersion(guide("all-archived", "ARCHIVED", TIME.plusHours(3), null));
        guides.saveVersion(guide("all-current", "ACTIVE", TIME.plusHours(2), null));

        assertEquals(List.of("all-archived", "all-current", "all-old"),
                guides.findAll().stream().map(GuideVersion::version)
                        .filter(id -> id.startsWith("all-")).toList());
        assertTrue(guides.findAvailable().stream()
                .noneMatch(item -> "all-archived".equals(item.version())));
        assertEquals("all-archived", guides.findVersion("all-archived").orElseThrow().version());
    }

    @Test
    void referenceCountQueryUsesCurrentQuestionVersionSchema() {
        // 题目内容已拆分到 teaching_question_version；查询必须仍可执行并返回 0。
        assertEquals(0, guides.countReferences("no-such-guide"));
    }

    @Test
    void referencesAndReadingsAreScopedByTheirCompositeKeys() {
        guides.saveVersion(guide("ref-a", "ACTIVE", TIME, null));
        guides.saveVersion(guide("ref-b", "ACTIVE", TIME, null));
        assertTrue(guides.findReference("TASK", "1").isEmpty());
        guides.saveReference("TASK", "1", "ref-a");
        guides.saveReference("MATERIAL", "1", "ref-a");
        guides.saveReference("TASK", "1", "ref-b");
        assertEquals(Optional.of("ref-b"), guides.findReference("TASK", "1"));
        assertEquals(Optional.of("ref-a"), guides.findReference("MATERIAL", "1"));

        ReadingRecord first = new ReadingRecord("u1", "ref-a", TIME, null, false);
        ReadingRecord later = new ReadingRecord("u1", "ref-a", TIME.plusDays(1), TIME.plusDays(1), true);
        guides.saveReadingRecord(first);
        guides.saveReadingRecord(later);
        guides.saveReadingRecord(first);
        assertEquals(Optional.of(later), guides.findReadingRecord("u1", "ref-a"));
        assertTrue(guides.findReadingRecord("u1", "ref-b").isEmpty());
        assertTrue(guides.findReadingRecord("u2", "ref-a").isEmpty());
    }

    @Test
    void callerRollbackRemovesFileVersionAndReferenceTogether() {
        String file = transaction.execute(status -> {
            String id = files.save("指南", "txt", new byte[]{1}, "admin", TIME, "GUIDE");
            guides.saveVersion(guide("rollback", "ACTIVE", TIME, id));
            guides.saveReference("TASK", "rollback-task", "rollback");
            status.setRollbackOnly();
            return id;
        });
        assertTrue(files.find(file).isEmpty());
        assertTrue(guides.findVersion("rollback").isEmpty());
        assertTrue(guides.findReference("TASK", "rollback-task").isEmpty());
    }
}
