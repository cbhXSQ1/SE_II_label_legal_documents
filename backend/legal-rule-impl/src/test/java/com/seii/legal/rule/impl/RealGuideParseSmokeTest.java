package com.seii.legal.rule.impl;

import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.rule.guide.GuideRule;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用真实指南 docx 验证解析结果。设置 REAL_GUIDE_PATH 时运行：
 * REAL_GUIDE_PATH=.../v1.2 中文裁判文书...docx mvn -pl legal-rule-impl test -Dtest=RealGuideParseSmokeTest
 */
@EnabledIfEnvironmentVariable(named = "REAL_GUIDE_PATH", matches = ".+")
class RealGuideParseSmokeTest {

    @Test
    void parsesRealGuideWithNamesAndDiagramRules() throws Exception {
        DefaultGuideRule rule = new DefaultGuideRule();
        byte[] docx = Files.readAllBytes(Path.of(System.getenv("REAL_GUIDE_PATH")));

        GuideRule.GuideContent content = rule.readLabels(docx, "docx");

        assertEquals(6, content.nonPropositionTypes().size());
        assertEquals(10, content.propositionTypes().size());
        assertEquals(5, content.relationTypes().size());
        assertEquals("争议焦点", nameOf(content, "IS"));
        assertEquals("合同及合同解释", nameOf(content, "SM-C"));
        assertEquals("法律条文", nameOf(content, "GM-L"));
        assertEquals("习惯与行业惯例", nameOf(content, "GM-U"));
        assertEquals("支持关系", content.relationTypes().get(0).name());
        assertEquals("solid", content.diagramRules().edges().get("S").nodeFill());
        assertEquals("hollow", content.diagramRules().edges().get("A").nodeFill());
        assertEquals("plus", content.diagramRules().edges().get("J").nodeFill());
        assertEquals("slash", content.diagramRules().edges().get("I").nodeFill());
        assertNotNull(content.diagramRules().nodes().get("GM-L"));
        assertTrue(content.diagramRules().legend().size() >= 5);
    }

    private static String nameOf(GuideRule.GuideContent content, String code) {
        return java.util.stream.Stream.concat(
                        content.propositionTypes().stream(),
                        content.nonPropositionTypes().stream())
                .filter(item -> code.equals(item.code()))
                .map(GuideTypeItem::name)
                .findFirst()
                .orElse(null);
    }
}
