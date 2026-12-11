package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.GuideCatalog;
import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Submission;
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
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 10, 0);

    private final DefaultExportRule rule = new DefaultExportRule();

    @Test
    void jsonContainsMappedFields() {
        String json = rule.toJson(context("Both"));

        assertTrue(json.contains("\"positions\""));
        assertTrue(json.contains("\"tags\""));
        assertTrue(json.contains("\"relations\""));
        assertTrue(json.contains("\"nesting\""));
        assertTrue(json.contains("v1.2"));
    }

    @Test
    void jsonMapsRealSubmissionAndFinalVersionIds() throws Exception {
        JsonNode json = OBJECT_MAPPER.readTree(rule.toJson(context("JSON")));

        JsonNode submission = json.path("submissions").get(0);
        assertEquals("s-1", submission.path("submissionId").asText());
        assertEquals("u1", submission.path("annotatorId").asText());
        assertEquals("张三", submission.path("annotatorName").asText());
        assertEquals("SUBMITTED", submission.path("status").asText());

        JsonNode finalVersion = json.path("finalVersion");
        assertEquals("f1", finalVersion.path("finalVersionId").asText());
        assertEquals("cut1", finalVersion.path("cutVersionId").asText());
        assertEquals("el1", finalVersion.path("elementVersionId").asText());
        assertEquals("rel1", finalVersion.path("relationVersionId").asText());
        assertEquals("diag1", finalVersion.path("diagramId").asText());

        JsonNode positions = json.path("positions");
        assertEquals("cut1", positions.path("cutVersionId").asText());
        assertTrue(positions.path("available").asBoolean());
        assertEquals("10,24", positions.path("cutPoints").get(0).asText());
        assertEquals("p1", positions.path("paragraphIds").get(0).asText());
        JsonNode element = positions.path("elements").get(0);
        assertEquals("e-1", element.path("elementId").asText());
        assertEquals("PROPOSITION", element.path("typeCode").asText());
        assertEquals(10, element.path("startOffset").asInt());
        assertEquals(18, element.path("endOffset").asInt());
        assertTrue(element.path("content").asText().contains("原告"));

        JsonNode tag = json.path("tags").path("items").get(0);
        assertEquals("e-1", tag.path("elementId").asText());
        assertEquals("PROPOSITION/主张", tag.path("label").asText());

        JsonNode relation = json.path("relations").path("items").get(0);
        assertEquals("r-1", relation.path("relationId").asText());
        assertEquals("e-1", relation.path("elementIds").get(0).asText());
        assertEquals("SUPPORT", relation.path("type").asText());

        JsonNode nesting = json.path("nesting");
        assertEquals("r-1", nesting.path("items").get(0).path("relationId").asText());
        assertEquals(2, nesting.path("items").get(0).path("nestingLevel").asInt());
        assertEquals(2, nesting.path("maxNestingLevel").asInt());

        JsonNode diagram = json.path("diagram");
        assertEquals("diag1", diagram.path("diagramId").asText());
        assertTrue(diagram.path("available").asBoolean());
        assertEquals("n1", diagram.path("nodes").get(0).asText());
        assertEquals("n1->n2", diagram.path("edges").get(0).asText());
    }

    @Test
    void excelIsTsv() {
        String excel = rule.toExcel(context("Excel"));

        assertTrue(excel.contains("\t"));
        assertTrue(excel.contains("命题"));
        assertTrue(excel.contains("标签"));
        assertTrue(excel.contains("关系"));
        assertTrue(excel.contains("s-1"));
    }

    @Test
    void excelNeutralizesFormulaInjectionCells() throws Exception {
        for (String prefix : List.of("=", "+", "-", "@")) {
            ExportRule.ExportPackageContext injected = withTaskName(context("Excel"),
                    prefix + "2+2");
            String tsv = rule.toExcel(injected);
            assertTrue(tsv.contains("'" + prefix + "2+2"), prefix + " should be neutralized");
        }

        Map<String, byte[]> entries = entries(rule.toPackage(
                withTaskName(context("Excel"), "=2+2")));
        Map<String, byte[]> xlsx = entries(entries.get("annotations.xlsx"));
        String sheet = new String(xlsx.get("xl/worksheets/sheet1.xml"), StandardCharsets.UTF_8);
        assertTrue(sheet.contains("&apos;=2+2"));
    }

    @Test
    void excelFormatIncludesXlsxAndOmitsJson() throws Exception {
        Map<String, byte[]> entries = entries(rule.toPackage(context("Excel")));

        assertTrue(entries.containsKey("manifest.json"));
        assertTrue(entries.containsKey("annotations.xlsx"));
        assertTrue(entries.containsKey("annotations.tsv"));
        assertFalse(entries.containsKey("annotations.json"));
        assertTrue(entries.containsKey("guide.json"));
        assertTrue(entries.containsKey("diagrams/diagram-diag1.json"));

        byte[] xlsx = entries.get("annotations.xlsx");
        assertEquals('P', xlsx[0]);
        assertEquals('K', xlsx[1]);
        JsonNode manifest = OBJECT_MAPPER.readTree(entries.get("manifest.json"));
        assertEquals("Excel", manifest.path("dataFormat").asText());
        assertEquals(1, manifest.path("submissionCount").asInt());
        assertEquals(1, manifest.path("documentCount").asInt());

        ExportRule.ImportPreview preview = rule.parseImport(rule.toPackage(context("Excel")), "v1.2");
        assertTrue(preview.errors().isEmpty());
        assertEquals(1, preview.submissionCount());
        assertEquals(1, preview.documentCount());
    }

    @Test
    void excelFileIsRealXlsx() throws Exception {
        Map<String, byte[]> entries = entries(rule.toPackage(context("Excel")));
        Map<String, byte[]> xlsx = entries(entries.get("annotations.xlsx"));

        assertTrue(xlsx.containsKey("[Content_Types].xml"));
        assertTrue(xlsx.containsKey("xl/workbook.xml"));
        assertTrue(xlsx.containsKey("xl/worksheets/sheet1.xml"));
        String sheet = new String(xlsx.get("xl/worksheets/sheet1.xml"), StandardCharsets.UTF_8);
        assertTrue(sheet.contains("s-1"));
        assertTrue(sheet.contains("类型"));
    }

    @Test
    void jsonFormatIncludesJsonAndOmitsSpreadsheet() throws Exception {
        Map<String, byte[]> entries = entries(rule.toPackage(context("JSON")));

        assertTrue(entries.containsKey("annotations.json"));
        assertFalse(entries.containsKey("annotations.tsv"));
        assertFalse(entries.containsKey("annotations.xlsx"));
        assertTrue(entries.containsKey("manifest.json"));
        assertTrue(entries.containsKey("guide.json"));
        JsonNode manifest = OBJECT_MAPPER.readTree(entries.get("manifest.json"));
        assertEquals("JSON", manifest.path("dataFormat").asText());

        ExportRule.ImportPreview preview = rule.parseImport(rule.toPackage(context("JSON")), "v1.2");
        assertTrue(preview.errors().isEmpty());
        assertEquals(1, preview.submissionCount());
    }

    @Test
    void bothFormatIncludesJsonAndSpreadsheet() throws Exception {
        Map<String, byte[]> entries = entries(rule.toPackage(context("两者")));

        assertTrue(entries.containsKey("annotations.json"));
        assertTrue(entries.containsKey("annotations.tsv"));
        assertTrue(entries.containsKey("annotations.xlsx"));
        JsonNode manifest = OBJECT_MAPPER.readTree(entries.get("manifest.json"));
        assertEquals("Both", manifest.path("dataFormat").asText());
    }

    @Test
    void dataOnlyExportOmitsDiagramEntries() throws Exception {
        Map<String, byte[]> entries = entries(rule.toPackage(context("JSON", "标注数据", "PNG")));

        assertTrue(entries.containsKey("annotations.json"));
        assertFalse(entries.keySet().stream().anyMatch(name -> name.startsWith("diagrams/")));
    }

    @Test
    void diagramOnlyExportWritesSelectedImage() throws Exception {
        Map<String, byte[]> png = entries(rule.toPackage(context("Excel", "论证图示", "PNG")));
        assertFalse(png.containsKey("annotations.xlsx"));
        assertFalse(png.containsKey("annotations.json"));
        byte[] pngBytes = png.get("diagrams/diagram-diag1.png");
        assertNotNull(pngBytes);
        assertTrue(pngBytes.length > 8);
        assertEquals(0x89, pngBytes[0] & 0xFF);
        assertEquals('P', pngBytes[1]);

        Map<String, byte[]> svg = entries(rule.toPackage(context("Excel", "论证图示", "SVG")));
        String svgText = new String(svg.get("diagrams/diagram-diag1.svg"), StandardCharsets.UTF_8);
        assertTrue(svgText.contains("<svg"));
        assertTrue(svg.containsKey("diagrams/diagram-diag1.json"));
    }

    @Test
    void packageHasZipMagicAndRequiredEntries() throws Exception {
        byte[] pkg = rule.toPackage(context("两者"));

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
        assertEquals("1.1", manifest.path("formatVersion").asText());
        assertEquals("t1", manifest.path("taskId").asText());
        assertEquals("期末练习", manifest.path("taskName").asText());
        assertEquals("v1.2", manifest.path("guideVersion").asText());
        assertEquals("doc1", manifest.path("documentId").asText());
        assertEquals("判决书", manifest.path("documentTitle").asText());
        assertEquals("张三", manifest.path("annotators").get(0).path("name").asText());
        assertEquals("u2", manifest.path("annotators").get(1).path("id").asText());
        assertEquals("王五", manifest.path("arbiter").path("name").asText());
        assertEquals(64, manifest.path("fingerprint").asText().length());

        JsonNode guide = OBJECT_MAPPER.readTree(entries.get("guide.json"));
        assertEquals("v1.2", guide.path("version").asText());
        assertTrue(guide.path("available").asBoolean());
        assertEquals("IS", guide.path("nonPropositionTypes").get(0).path("code").asText());
        assertEquals("争议焦点", guide.path("nonPropositionTypes").get(0).path("name").asText());
        assertEquals("SF", guide.path("propositionTypes").get(0).path("code").asText());
        assertEquals("solid", guide.path("diagramRules").path("edges").path("S").path("nodeFill").asText());
        assertEquals("plus", guide.path("diagramRules").path("edges").path("M").path("nodeFill").asText());
        assertTrue(OBJECT_MAPPER.readTree(entries.get("annotations.json"))
                .path("taskName").asText().contains("期末练习"));
    }

    @Test
    void packageImportPreservesManifestMetadata() {
        ExportRule.ImportPreview preview = rule.parseImport(rule.toPackage(context("Both")), "v1.2");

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
    void fingerprintStableAcrossPackagesAndFormats() throws Exception {
        byte[] pkg = rule.toPackage(context("Both"));
        ExportRule.ImportPreview fromBoth = rule.parseImport(pkg, "v1.2");
        ExportRule.ImportPreview fromExcel = rule.parseImport(rule.toPackage(context("Excel")), "v1.2");
        ExportRule.ImportPreview fromJson = rule.parseImport(rule.toPackage(context("JSON")), "v1.2");
        ExportRule.ImportPreview changed = rule.parseImport(rule.toPackage(context("Both")), "v1.2");

        assertNotNull(fromBoth.fingerprint());
        assertEquals(64, fromBoth.fingerprint().length());
        assertEquals(fromBoth.fingerprint(), fromExcel.fingerprint());
        assertEquals(fromBoth.fingerprint(), fromJson.fingerprint());
        assertEquals(fromBoth.fingerprint(), changed.fingerprint());
        assertEquals(fromBoth.fingerprint(),
                OBJECT_MAPPER.readTree(entries(pkg).get("manifest.json")).path("fingerprint").asText());
        assertNotEquals(fromBoth.fingerprint(),
                rule.parseImport(rule.toPackage(context("Both", "2026-12-01T11:00:00")), "v1.2")
                        .fingerprint());
    }

    @Test
    void packageImportReportsGuideVersionMismatch() {
        ExportRule.ImportPreview preview = rule.parseImport(rule.toPackage(context("Both")), "v1.3");

        assertFalse(preview.guideVersionMatch());
        assertTrue(preview.warnings().stream()
                .anyMatch(warning -> warning.contains("指南版本不一致")));
        assertTrue(preview.errors().isEmpty());
    }

    @Test
    void nonZipFilesAreRejected() {
        String json = rule.toJson(context("JSON"));
        ExportRule.ImportPreview fromJson = rule.parseImport(
                json.getBytes(StandardCharsets.UTF_8), "v1.2");
        ExportRule.ImportPreview fromTsv = rule.parseImport(
                rule.toExcel(context("Excel")).getBytes(StandardCharsets.UTF_8), "v1.2");
        ExportRule.ImportPreview csv = rule.parseImport(
                "taskName,guideVersion,documentCount,submissionCount\n导入任务,v1.2,2,3\n"
                        .getBytes(StandardCharsets.UTF_8), "v1.2");

        assertTrue(fromJson.errors().contains("仅支持 ZIP 导出包"));
        assertTrue(fromTsv.errors().contains("仅支持 ZIP 导出包"));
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
    void malformedManifestIsReported() throws Exception {
        ExportRule.ImportPreview preview = rule.parseImport(
                zipWith("manifest.json", "{ 这不是 JSON"), "v1.2");

        assertTrue(preview.errors().contains("manifest.json 格式错误"));
    }

    @Test
    void foreignZipIsReportedAsNotOurPackage() throws Exception {
        ExportRule.ImportPreview preview = rule.parseImport(
                zipWith("manifest.json", "{\"name\":\"其他系统的导出包\"}"), "v1.2");

        assertTrue(preview.errors().contains("不是本系统的导出包，请上传由本系统导出的 ZIP 文件"));
    }

    @Test
    void manifestWithForeignFormatIsRejected() throws Exception {
        ExportRule.ImportPreview preview = rule.parseImport(
                zipWith("manifest.json",
                        "{\"format\":\"other-system-zip\",\"taskId\":\"t1\",\"guideVersion\":\"v1.2\"}"),
                "v1.2");

        assertTrue(preview.errors().stream().anyMatch(error -> error.contains("不是本系统的导出包")));
    }

    @Test
    void zipWithHighCompressionRatioIsRejected() throws Exception {
        ExportRule.ImportPreview preview = rule.parseImport(
                zipBomb("manifest.json", 2 * 1024 * 1024), "v1.2");

        assertTrue(preview.errors().stream().anyMatch(error -> error.contains("压缩炸弹")));
        assertTrue(preview.errors().stream().anyMatch(error -> error.contains("拒绝")));
    }

    @Test
    void zipWithTooManyEntriesIsRejected() throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(output)) {
            for (int index = 0; index < 2001; index++) {
                zip.putNextEntry(new ZipEntry("entry-" + index + ".txt"));
                zip.write('x');
                zip.closeEntry();
            }
        }

        ExportRule.ImportPreview preview = rule.parseImport(output.toByteArray(), "v1.2");

        assertTrue(preview.errors().stream().anyMatch(error -> error.contains("压缩炸弹")));
    }

    private byte[] zipBomb(String entryName, int size) throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry(entryName));
            zip.write(new byte[size]);
            zip.closeEntry();
        }
        return output.toByteArray();
    }

    private byte[] zipWith(String entryName, String content) throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry(entryName));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return output.toByteArray();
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

    private ExportRule.ExportPackageContext context(String dataFormat) {
        return context(dataFormat, "2026-12-01T10:00:00");
    }

    private ExportRule.ExportPackageContext context(String dataFormat, String exportedAt) {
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
                        "admin", "ACTIVE",
                        List.of(new GuideTypeItem("IS", "争议焦点", "非命题")),
                        List.of(new GuideTypeItem("SF", "个别事实判断", "事实")),
                        GuideCatalog.relationTypes(), GuideCatalog.diagramRules(), null),
                exportedAt,
                dataFormat,
                "PNG",
                "两者",
                List.of(submission()),
                cutVersion(),
                List.of(element()),
                List.of(relation()),
                diagram());
    }

    private ExportRule.ExportPackageContext withTaskName(
            ExportRule.ExportPackageContext base, String taskName) {
        return new ExportRule.ExportPackageContext(
                base.version(), base.taskId(), taskName, base.guideVersion(),
                base.documentIds(), base.documentId(), base.documentTitle(),
                base.annotators(), base.arbiter(), base.guide(), base.exportedAt(),
                base.dataFormat(), base.diagramFormat(), base.content(),
                base.submissions(), base.cutVersion(), base.elements(),
                base.relations(), base.diagram());
    }

    private ExportRule.ExportPackageContext context(
            String dataFormat, String content, String diagramFormat) {
        ExportRule.ExportPackageContext base = context(dataFormat);
        return new ExportRule.ExportPackageContext(
                base.version(), base.taskId(), base.taskName(), base.guideVersion(),
                base.documentIds(), base.documentId(), base.documentTitle(),
                base.annotators(), base.arbiter(), base.guide(), base.exportedAt(),
                dataFormat, diagramFormat, content,
                base.submissions(), base.cutVersion(), base.elements(),
                base.relations(), base.diagram());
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
                "diag1", "v1.2", "u1", NOW, "CONFIRMED");
    }

    private Submission submission() {
        return new Submission("s-1", "t1", "doc1", RoundType.STRUCTURED, "r1", "u1", NOW,
                "v1.2", "{\"content\":true}", SubmissionStatus.SUBMITTED, null);
    }

    private CutVersion cutVersion() {
        return new CutVersion("cut1", "t1", "doc1", "u1", RoundType.STRUCTURED, "r1",
                List.of("10,24"), List.of("p1"), NOW);
    }

    private Element element() {
        return new Element("e-1", "cut1", "el1", "p1", "PROPOSITION", "主张", 1,
                10, 18, true, null, "原告主张成立");
    }

    private Relation relation() {
        return new Relation("r-1", "rel1", "1", "SUPPORT", List.of("e-1", "e-2"), "正向",
                "e-1 -> e-2", 2);
    }

    private Diagram diagram() {
        return new Diagram("diag1", "rel1", List.of("n1", "n2"), List.of("n1->n2"), "{}", 3,
                "APPROVED", "u1", NOW);
    }
}
