package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.rule.export.ExportRule;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

class DefaultExportRuleTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final DefaultExportRule rule = new DefaultExportRule();

    @Test
    void jsonContainsMappedFields() {
        String json = rule.toJson(version());

        assertTrue(json.contains("\"positions\""));
        assertTrue(json.contains("\"tags\""));
        assertTrue(json.contains("\"relations\""));
        assertTrue(json.contains("\"nesting\""));
        assertTrue(json.contains("v1.2"));
    }

    @Test
    void excelIsTsv() {
        String excel = rule.toExcel(version());

        assertTrue(excel.contains("\t"));
        assertTrue(excel.contains("命题"));
        assertTrue(excel.contains("标签"));
        assertTrue(excel.contains("关系"));
    }

    @Test
    void packageHasZipMagicAndRequiredEntries() throws Exception {
        byte[] pkg = rule.toPackage(context());

        assertTrue(pkg.length > 4);
        assertEquals('P', pkg[0]);
        assertEquals('K', pkg[1]);
        assertEquals(0x03, pkg[2]);
        assertEquals(0x04, pkg[3]);

        Map<String, byte[]> entries = entries(pkg);
        assertTrue(entries.containsKey("manifest.json"));
        assertTrue(entries.containsKey("annotations.tsv"));
        assertTrue(entries.containsKey("annotations.json"));
        assertTrue(entries.containsKey("guide.json"));
        assertTrue(entries.containsKey("diagrams/README.txt"));
        assertTrue(entries.containsKey("diagrams/diagram-diag1.json"));

        JsonNode manifest = OBJECT_MAPPER.readTree(entries.get("manifest.json"));
        assertEquals("1.0", manifest.path("formatVersion").asText());
        assertEquals("t1", manifest.path("taskId").asText());
        assertEquals("期末练习", manifest.path("taskName").asText());
        assertEquals("v1.2", manifest.path("guideVersion").asText());
        assertEquals("doc1", manifest.path("documentId").asText());
        assertEquals("判决书", manifest.path("documentTitle").asText());
        assertEquals("张三", manifest.path("annotators").get(0).path("name").asText());
        assertEquals("u2", manifest.path("annotators").get(1).path("id").asText());
        assertEquals("王五", manifest.path("arbiter").path("name").asText());

        JsonNode guide = OBJECT_MAPPER.readTree(entries.get("guide.json"));
        assertEquals("v1.2", guide.path("version").asText());
        assertTrue(guide.path("available").asBoolean());
        assertTrue(OBJECT_MAPPER.readTree(entries.get("annotations.json"))
                .path("taskName").asText().contains("期末练习"));
    }

    @Test
    void packageImportPreservesManifestMetadata() {
        ExportRule.ImportPreview preview = rule.parseImport(rule.toPackage(context()), "v1.2");

        assertEquals("期末练习", preview.taskName());
        assertEquals("t1", preview.taskId());
        assertEquals("v1.2", preview.guideVersion());
        assertEquals("v1.2", preview.currentGuideVersion());
        assertEquals("doc1", preview.documentId());
        assertEquals("判决书", preview.documentTitle());
        assertEquals(List.of("doc1"), preview.documentIds());
        assertEquals(List.of("u1", "u2"), preview.annotatorIds());
        assertEquals(List.of("张三", "李四"), preview.annotatorNames());
        assertEquals("arb", preview.arbiterId());
        assertEquals("王五", preview.arbiterName());
        assertEquals(1, preview.documentCount());
        assertEquals(1, preview.submissionCount());
        assertTrue(preview.guideVersionMatch());
        assertTrue(preview.errors().isEmpty());
        assertTrue(preview.warnings().isEmpty());
    }

    @Test
    void packageImportReportsGuideVersionMismatch() {
        ExportRule.ImportPreview preview = rule.parseImport(rule.toPackage(context()), "v1.3");

        assertFalse(preview.guideVersionMatch());
        assertTrue(preview.warnings().stream()
                .anyMatch(warning -> warning.contains("指南版本不一致")));
        assertTrue(preview.errors().isEmpty());
    }

    @Test
    void nonZipFilesAreRejected() {
        ExportRule.ImportPreview json = rule.parseImport(
                rule.toJson(version()).getBytes(StandardCharsets.UTF_8), "v1.2");
        ExportRule.ImportPreview tsv = rule.parseImport(
                rule.toExcel(version()).getBytes(StandardCharsets.UTF_8), "v1.2");
        ExportRule.ImportPreview csv = rule.parseImport(
                "taskName,guideVersion,documentCount,submissionCount\n导入任务,v1.2,2,3\n"
                        .getBytes(StandardCharsets.UTF_8), "v1.2");

        assertTrue(json.errors().contains("仅支持 ZIP 导出包"));
        assertTrue(tsv.errors().contains("仅支持 ZIP 导出包"));
        assertTrue(csv.errors().contains("仅支持 ZIP 导出包"));
        assertTrue(rule.parseImport(new byte[0], "v1.2").errors().contains("导入文件为空"));
    }

    @Test
    void missingManifestIsReported() throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry("annotations.tsv"));
            zip.write("类型\t对象\t值\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        ExportRule.ImportPreview preview = rule.parseImport(output.toByteArray(), "v1.2");

        assertTrue(preview.errors().contains("导出包缺少 manifest.json"));
    }

    @Test
    void fileNameExistsIgnoresCaseAndBlanks() {
        assertTrue(rule.fileNameExists("Report.json", List.of("report.json")));
        assertFalse(rule.fileNameExists("other.json", List.of("report.json")));
        assertFalse(rule.fileNameExists(" ", List.of("report.json")));
    }

    @Test
    void assembleSelectsDataDiagramOrBoth() {
        assertTrue(rule.assemble(version(), "标注数据").contains("标注数据"));
        assertFalse(rule.assemble(version(), "标注数据").contains("论证图示"));
        assertTrue(rule.assemble(version(), "图示").contains("论证图示"));
        assertFalse(rule.assemble(version(), "图示").contains("标注数据"));
        String both = rule.assemble(version(), "两者");
        assertTrue(both.contains("标注数据"));
        assertTrue(both.contains("论证图示"));
    }

    private ExportRule.ExportPackageContext context() {
        return new ExportRule.ExportPackageContext(
                version(),
                "t1",
                "期末练习",
                "v1.2",
                List.of("doc1"),
                "doc1",
                "判决书",
                List.of(new ExportRule.Annotator("u1", "张三"),
                        new ExportRule.Annotator("u2", "李四")),
                new ExportRule.Annotator("arb", "王五"),
                new GuideVersion("v1.2", "课程组", LocalDateTime.of(2026, 11, 1, 9, 0),
                        "admin", "ACTIVE", List.of("非命题"), List.of("命题"),
                        List.of("支持"), "规则说明", null),
                "2026-12-01T10:00:00",
                "Excel",
                "PNG",
                "两者");
    }

    private Map<String, byte[]> entries(byte[] pkg) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(
                new ByteArrayInputStream(pkg), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    entries.put(entry.getName(), zip.readAllBytes());
                }
            }
        }
        assertNotNull(entries);
        return entries;
    }

    private FinalVersion version() {
        return new FinalVersion(
                "f1", "t1", "doc1", "r1", VersionType.FINAL, "cut1", "el1", "rel1",
                "diag1", "v1.2", "u1", LocalDateTime.of(2026, 12, 1, 10, 0), "CONFIRMED");
    }
}
