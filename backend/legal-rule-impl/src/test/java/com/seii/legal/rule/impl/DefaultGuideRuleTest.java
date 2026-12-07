package com.seii.legal.rule.impl;

import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.rule.guide.GuideRule;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
}
