package com.seii.legal.rule.impl;

import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.data.entity.GuideCatalog;
import com.seii.legal.data.entity.GuideDiagramRules;
import com.seii.legal.data.entity.GuideRelationItem;
import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.rule.guide.GuideRule;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultGuideRuleTest {

    private final DefaultGuideRule rule = new DefaultGuideRule();

    @Test
    void readLabelsParsesPrefixedSections() {
        String text = "非命题要素：IS, AS、SS\n"
                + "命题要素: SF GF SM GM\n"
                + "关系类型：S,J,M,A,I\n"
                + "图示规则：支持关系用实心圆\n";

        GuideRule.GuideContent content = rule.readLabels(text.getBytes(StandardCharsets.UTF_8), "txt");

        assertEquals(List.of("IS", "AS", "SS"), codes(content.nonPropositionTypes()));
        assertEquals(List.of("SF", "GF", "SM", "GM"), codes(content.propositionTypes()));
        assertEquals(List.of("S", "A", "J", "M", "I"), relationCodes(content.relationTypes()));
        assertNotNull(content.diagramRules());
        assertFalse(content.diagramRules().legend().isEmpty());
        assertEquals("争议焦点", content.nonPropositionTypes().get(0).name());
    }

    @Test
    void readLabelsParsesNameAndCodePairs() {
        String text = "命题要素：SF（个别事实判断）、GM-L（法律条文）\n"
                + "关系类型：S（支持关系）、A（反对关系）\n";

        GuideRule.GuideContent content = rule.readLabels(text.getBytes(StandardCharsets.UTF_8), "txt");

        assertEquals(List.of("SF", "GM-L"), codes(content.propositionTypes()));
        assertEquals("法律条文", content.propositionTypes().get(1).name());
        assertEquals("一般规范", content.propositionTypes().get(1).group());
        assertEquals(List.of("S", "A"), relationCodes(content.relationTypes()));
    }

    @Test
    void parseLabelsReportsZeroLabelsWithoutDefaultContent() {
        GuideRule.GuideParseResult result = rule.parseLabels(new byte[0], "txt");

        assertEquals(0, result.parsedCount());
        assertTrue(result.content().nonPropositionTypes().isEmpty());
        assertTrue(result.content().propositionTypes().isEmpty());
        assertTrue(result.content().relationTypes().isEmpty());
        assertTrue(result.content().diagramRules().nodes().isEmpty());
        assertTrue(result.content().diagramRules().edges().isEmpty());
        assertTrue(result.content().diagramRules().legend().isEmpty());
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("未从指南文件中解析到任何标签")));
        assertFalse(result.canSave());
    }

    @Test
    void parseLabelsReportsMissingSectionsAndWarnings() {
        String text = "命题要素：SF（个别事实判断）、GM-L（法律条文）\n"
                + "关系类型：S（支持关系）\n";
        GuideRule.GuideParseResult result = rule.parseLabels(text.getBytes(StandardCharsets.UTF_8), "txt");

        assertEquals(3, result.parsedCount());
        assertTrue(result.errors().contains("指南缺少非命题要素"));
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("图示规则")));
        assertFalse(result.canSave());
    }

    @Test
    void parseLabelsRejectsConflictingDuplicateCodes() {
        String text = "命题要素：SF（个别事实判断）、SF（另一个名字）\n"
                + "关系类型：S（支持关系）\n";
        GuideRule.GuideParseResult result = rule.parseLabels(text.getBytes(StandardCharsets.UTF_8), "txt");

        assertTrue(result.errors().stream().anyMatch(error -> error.contains("标签代码重复")
                && error.contains("SF")));
        assertFalse(result.canSave());
    }

    @Test
    void readLabelsHandlesNullFileAndBom() {
        GuideRule.GuideContent nullContent = rule.readLabels(null, null);
        assertTrue(codes(nullContent.nonPropositionTypes()).isEmpty());

        String text = "\uFEFF关系类型：S、J\n";
        GuideRule.GuideContent content = rule.readLabels(text.getBytes(StandardCharsets.UTF_8), "txt");
        assertEquals(List.of("S", "J"), relationCodes(content.relationTypes()));
    }

    @Test
    void readLabelsExtractsLabelsFromDocxDocumentXml() throws IOException {
        byte[] docx = docx("""
                <w:document><w:body>
                <w:p><w:r><w:t>非命题要素：IS、AS、SS</w:t></w:r></w:p>
                <w:p><w:r><w:t>命题要素：SF、GF、SM</w:t></w:r></w:p>
                <w:p><w:r><w:t>关系类型：S、J</w:t></w:r></w:p>
                </w:body></w:document>
                """);

        GuideRule.GuideContent content = rule.readLabels(docx, "docx");

        assertEquals(List.of("IS", "AS", "SS"), codes(content.nonPropositionTypes()));
        assertEquals(List.of("SF", "GF", "SM"), codes(content.propositionTypes()));
        assertEquals(List.of("S", "J"), relationCodes(content.relationTypes()));
    }

    @Test
    void readLabelsParsesDocxTablesWithNamesDescriptionsAndDiagramRules() throws IOException {
        byte[] docx = docx("""
                <w:document><w:body>
                <w:tbl>
                  <w:tr><w:tc><w:p><w:r><w:t>代码</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>名称</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>定义说明</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>IS</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>争议焦点</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>法院对争议的概括表达</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
                <w:tbl>
                  <w:tr><w:tc><w:p><w:r><w:t>事实</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>个别事实判断（SF）</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>一般事实判断（GF）</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>规范</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>个别规范判断（SM）</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>一般规范判断（GM）</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>GM-L</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>法律条文</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>直接引用法条</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
                <w:tbl>
                  <w:tr><w:tc><w:p><w:r><w:t>关系类型</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>基本结构</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>表达形式</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>支持关系（Support，S）</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>任意两个命题的有序对</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>S(pi, pj)</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>反对关系（Attack，A）</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>任意两个命题的有序对</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>A(po, pc)</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
                <w:tbl>
                  <w:tr><w:tc><w:p><w:r><w:t>关系类型</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>图示方法</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>支持关系</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>使用带实心圆节点的有向边表示</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>反对关系</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>使用带空心圆节点的有向边表示</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
                </w:body></w:document>
                """);

        GuideRule.GuideContent content = rule.readLabels(docx, "docx");

        assertEquals("争议焦点", content.nonPropositionTypes().get(0).name());
        assertEquals("法院对争议的概括表达", content.nonPropositionTypes().get(0).description());
        assertEquals(List.of("SF", "GF", "SM", "GM", "GM-L"), codes(content.propositionTypes()));
        assertEquals("事实", content.propositionTypes().get(0).group());
        assertEquals("一般规范", content.propositionTypes().get(3).group());
        assertEquals("法律条文", content.propositionTypes().get(4).name());
        assertEquals(List.of("S", "A"), relationCodes(content.relationTypes()));
        assertEquals("支持关系", content.relationTypes().get(0).name());
        GuideDiagramRules rules = content.diagramRules();
        assertEquals("solid", rules.edges().get("S").nodeFill());
        assertEquals("hollow", rules.edges().get("A").nodeFill());
        assertTrue(rules.edges().get("S").arrow());
        assertFalse(rules.legend().isEmpty());
    }

    @Test
    void defaultCatalogMatchesGuideV12DiagramRules() {
        GuideDiagramRules rules = GuideCatalog.diagramRules();
        assertEquals(10, rules.nodes().size());
        for (var node : rules.nodes().values()) {
            assertEquals("rect", node.shape());
            assertEquals("light", node.fill());
            assertEquals("#409eff", node.color());
        }
        assertEquals(5, rules.edges().size());
        assertTrue(rules.edges().keySet().containsAll(List.of("S", "A", "J", "M", "I")));
        assertEquals("solid", rules.edges().get("S").lineStyle());
        assertEquals("solid", rules.edges().get("A").lineStyle());
        assertEquals("solid", rules.edges().get("J").lineStyle());
        assertEquals("solid", rules.edges().get("M").lineStyle());
        assertEquals("solid", rules.edges().get("I").lineStyle());
        assertEquals("#303133", rules.edges().get("S").color());
        assertEquals("#303133", rules.edges().get("A").color());
        assertEquals("#409eff", rules.edges().get("J").color());
        assertEquals("#409eff", rules.edges().get("M").color());
        assertEquals("#606266", rules.edges().get("I").color());
        assertEquals("square", rules.edges().get("I").nodeShape());
        assertEquals("slash", rules.edges().get("I").nodeFill());
    }

    @Test
    void readLabelsRejectsInvalidDocx() {
        BusinessException broken = assertThrows(BusinessException.class,
                () -> rule.readLabels("不是压缩包".getBytes(StandardCharsets.UTF_8), "docx"));
        assertEquals("指南文件格式不正确或无法解析", broken.getMessage());

        BusinessException noDocument = assertThrows(BusinessException.class,
                () -> rule.readLabels(zipWithoutDocument(), "docx"));
        assertEquals("指南文件格式不正确或无法解析", noDocument.getMessage());
    }

    @Test
    void parseLabelsReportsMissingLabelsForDocxWithoutThrowing() throws IOException {
        byte[] docx = docx("<w:document><w:body><w:p><w:r><w:t>这是一份没有标签的说明</w:t></w:r></w:p></w:body></w:document>");

        GuideRule.GuideParseResult result = rule.parseLabels(docx, "docx");

        assertEquals(0, result.parsedCount());
        assertEquals("未从指南文件中解析到任何标签", result.errors().get(0));
        assertTrue(rule.readLabels(docx, "docx").propositionTypes().isEmpty());
    }

    @Test
    void canSaveVersionRejectsDuplicateAndBlankVersions() {
        GuideVersion existing = new GuideVersion("v1.0", "scope", LocalDateTime.now(), "op",
                "ACTIVE", List.of(), List.of(), List.of(), GuideCatalog.diagramRules(), null);

        assertFalse(rule.canSaveVersion("v1.0", List.of(existing)));
        assertFalse(rule.canSaveVersion(" V1.0 ", List.of(existing)));
        assertTrue(rule.canSaveVersion("v1.1", List.of(existing)));
        assertTrue(rule.canSaveVersion("v1.0", List.of()));
        assertFalse(rule.canSaveVersion(" ", List.of(existing)));
        assertFalse(rule.canSaveVersion(null, List.of(existing)));
    }

    @Test
    void readOnlyAndReferenceHooksAreNoOps() {
        GuideVersion version = new GuideVersion("v1.0", "scope", LocalDateTime.now(), "op",
                "ACTIVE", List.of(), List.of(), List.of(), GuideCatalog.diagramRules(), null);

        rule.ensureReadOnly(version);
        rule.registerReference("TASK", "t1", "v1.0");
        rule.ensureReadOnly(null);
        rule.registerReference(null, null, null);
    }

    private static List<String> codes(List<GuideTypeItem> items) {
        return items.stream().map(GuideTypeItem::code).toList();
    }

    private static List<String> relationCodes(List<GuideRelationItem> items) {
        return items.stream().map(GuideRelationItem::code).toList();
    }

    private static byte[] docx(String documentXml) throws IOException {
        return zipEntry("word/document.xml", documentXml);
    }

    private static byte[] zipWithoutDocument() {
        try {
            return zipEntry("word/styles.xml", "<styles/>");
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static byte[] zipEntry(String name, String content) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return out.toByteArray();
    }
}
