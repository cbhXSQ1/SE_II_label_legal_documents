package com.seii.legal.rule.impl;

import com.seii.legal.common.exception.BusinessException;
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

        assertEquals(List.of("IS", "AS", "SS"), content.nonPropositionTypes());
        assertEquals(List.of("SF", "GF", "SM", "GM"), content.propositionTypes());
        assertEquals(List.of("S", "J", "M", "A", "I"), content.relationTypes());
        assertEquals(List.of("支持关系用实心圆"), content.diagramRules());
    }

    @Test
    void readLabelsFallsBackToDefaultListsWhenEmpty() {
        GuideRule.GuideContent content = rule.readLabels(new byte[0], "txt");

        assertTrue(content.nonPropositionTypes().contains("IS"));
        assertTrue(content.propositionTypes().contains("SF"));
        assertTrue(content.relationTypes().contains("S"));
        assertFalse(content.diagramRules().isEmpty());
    }

    @Test
    void readLabelsHandlesNullFileAndBom() {
        GuideRule.GuideContent nullContent = rule.readLabels(null, null);
        assertTrue(nullContent.nonPropositionTypes().contains("Non-O"));

        String text = "\uFEFF关系类型：S、J\n";
        GuideRule.GuideContent content = rule.readLabels(text.getBytes(StandardCharsets.UTF_8), "txt");
        assertEquals(List.of("S", "J"), content.relationTypes());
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

        assertEquals(List.of("IS", "AS", "SS"), content.nonPropositionTypes());
        assertEquals(List.of("SF", "GF", "SM"), content.propositionTypes());
        assertEquals(List.of("S", "J"), content.relationTypes());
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
    void readLabelsRejectsDocxWithoutLabels() throws IOException {
        byte[] docx = docx("<w:document><w:body><w:p><w:r><w:t>这是一份没有标签的说明</w:t></w:r></w:p></w:body></w:document>");

        BusinessException exception = assertThrows(BusinessException.class,
                () -> rule.readLabels(docx, "docx"));
        assertEquals("指南文件格式不正确或无法解析", exception.getMessage());
    }

    @Test
    void canSaveVersionRejectsDuplicateAndBlankVersions() {
        GuideVersion existing = new GuideVersion("v1.0", "scope", LocalDateTime.now(), "op",
                "ACTIVE", List.of(), List.of(), List.of(), "", null);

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
                "ACTIVE", List.of(), List.of(), List.of(), "", null);

        rule.ensureReadOnly(version);
        rule.registerReference("TASK", "t1", "v1.0");
        rule.ensureReadOnly(null);
        rule.registerReference(null, null, null);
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
