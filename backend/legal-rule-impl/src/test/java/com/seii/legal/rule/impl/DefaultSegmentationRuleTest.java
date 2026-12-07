package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.data.entity.Agreement;
import com.seii.legal.rule.annotation.SegmentationRule.CutOperation;
import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultSegmentationRuleTest {

    private final DefaultSegmentationRule rule = new DefaultSegmentationRule();

    @Test
    void cutPointsUseSentenceDelimiterOffsets() {
        assertEquals(List.of(2, 4), rule.cutPoints("甲。乙；丙", "v1.2"));
        assertEquals(List.of(5), rule.cutPoints("合同成立，自成立时生效。", "v1.2"));
    }

    @Test
    void cutPointsKeepQuotedContentTogether() {
        assertEquals(List.of(2, 6), rule.cutPoints("所谓“合同”是指协议。", "v1.2"));
    }

    @Test
    void cutPointsAttachTransitionToFollowingClause() {
        assertEquals(List.of(3), rule.cutPoints("甲违约因此乙可以解除合同。", "v1.2"));
    }

    @Test
    void numberParagraphsFollowsCutPoints() {
        assertEquals(List.of("P1", "P2", "P3"), rule.numberParagraphs(List.of(2, 4), "甲。乙；丙"));
        assertEquals(List.of("P1", "P2"), rule.numberParagraphs(List.of(5), "合同成立，自成立时生效。"));
    }

    @Test
    void renumberSortsAndMergesTouchingPoints() {
        assertEquals(List.of(2, 3, 4, 6), rule.renumber(List.of(4, 2, 3, 6, 4), CutOperation.SPLIT));
        assertEquals(List.of(2, 4, 6), rule.renumber(List.of(4, 2, 3, 6), CutOperation.MERGE));
    }

    @Test
    void findUncutReportsMissingSentenceDelimiter() {
        assertEquals(List.of(4), rule.findUncut(List.of(2), "甲。乙；丙"));
        assertTrue(rule.findUncut(List.of(2, 4), "甲。乙；丙").isEmpty());
    }

    @Test
    void compareCutUsesTwoTimesMatchedOverTotal() {
        Agreement agreement = rule.compareCut(List.of(2, 4), List.of(2, 4, 6));
        assertEquals(0.8, agreement.agreement(), 1.0e-9);
        assertEquals(0.2, agreement.difference(), 1.0e-9);
        assertEquals(1, agreement.items().size());
        assertEquals("6", agreement.items().get(0).valueB());
        assertEquals(1.0, rule.compareCut(List.of(2, 4), List.of(4, 2)).agreement(), 1.0e-9);
        assertEquals(0.0, rule.compareCut(List.of(), List.of()).agreement(), 1.0e-9);
        assertEquals("无数据", rule.compareCut(List.of(), List.of()).items().get(0).type());
    }
}
