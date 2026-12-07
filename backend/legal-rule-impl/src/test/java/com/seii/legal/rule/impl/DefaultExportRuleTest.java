package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.rule.export.ExportRule;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultExportRuleTest {

    private final DefaultExportRule rule = new DefaultExportRule();

    @Test
    void jsonContainsMappedFieldsAndRoundTripsThroughImportPreview() {
        FinalVersion version = version();
        String json = rule.toJson(version);

        assertTrue(json.contains("\"positions\""));
        assertTrue(json.contains("\"tags\""));
        assertTrue(json.contains("\"relations\""));
        assertTrue(json.contains("\"nesting\""));
        assertTrue(json.contains("v1.2"));

        ExportRule.ImportPreview preview = rule.parseImport(
                json.getBytes(StandardCharsets.UTF_8), "v1.2");

        assertEquals("t1", preview.taskName());
        assertEquals(1, preview.documentCount());
        assertEquals(1, preview.submissionCount());
        assertTrue(preview.guideVersionMatch());
        assertTrue(preview.errors().isEmpty());
    }

    @Test
    void excelIsTsvAndRoundTripsThroughImportPreview() {
        String excel = rule.toExcel(version());

        assertTrue(excel.contains("\t"));
        assertTrue(excel.contains("命题"));
        assertTrue(excel.contains("标签"));
        assertTrue(excel.contains("关系"));

        ExportRule.ImportPreview preview = rule.parseImport(
                excel.getBytes(StandardCharsets.UTF_8), "v1.2");
        assertEquals(1, preview.documentCount());
        assertEquals(1, preview.submissionCount());
        assertTrue(preview.errors().isEmpty());
    }

    @Test
    void importPreviewReportsGuideVersionMismatch() {
        ExportRule.ImportPreview preview = rule.parseImport(
                rule.toJson(version()).getBytes(StandardCharsets.UTF_8), "v1.3");

        assertFalse(preview.guideVersionMatch());
        assertTrue(preview.errors().contains("指南版本不一致"));
    }

    @Test
    void importPreviewParsesCsvHeaderAndCounts() {
        String csv = "taskName,guideVersion,documentCount,submissionCount\n"
                + "导入任务,v1.2,2,3\n";

        ExportRule.ImportPreview preview = rule.parseImport(
                csv.getBytes(StandardCharsets.UTF_8), "v1.2");

        assertEquals("导入任务", preview.taskName());
        assertEquals(2, preview.documentCount());
        assertEquals(3, preview.submissionCount());
        assertTrue(preview.errors().isEmpty());
    }

    @Test
    void importPreviewParsesChineseTsvRows() {
        String tsv = "类型\t对象\t值\n"
                + "任务名称\t任务\t期末练习\n"
                + "指南版本\t指南\tv1.2\n"
                + "文书\t文书标识\tD1\n"
                + "文书\t文书标识\tD2\n"
                + "提交\t提交标识\tS1\n";

        ExportRule.ImportPreview preview = rule.parseImport(
                tsv.getBytes(StandardCharsets.UTF_8), "v1.2");

        assertEquals("期末练习", preview.taskName());
        assertEquals(2, preview.documentCount());
        assertEquals(1, preview.submissionCount());
        assertTrue(preview.errors().isEmpty());
    }

    @Test
    void emptyAndInvalidFilesReportErrors() {
        assertFalse(rule.parseImport(new byte[0], "v1.2").errors().isEmpty());
        assertTrue(rule.parseImport("{bad".getBytes(StandardCharsets.UTF_8), "v1.2")
                .errors().contains("JSON 格式错误"));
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

    private FinalVersion version() {
        return new FinalVersion(
                "f1", "t1", "doc1", "r1", VersionType.FINAL, "cut1", "el1", "rel1",
                "diag1", "v1.2", "u1", LocalDateTime.of(2026, 12, 1, 10, 0), "CONFIRMED");
    }
}
