package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.DiagramReview;
import com.seii.legal.data.entity.DiffItem;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class DefaultAdjudicationRuleTest {

    private final DefaultAdjudicationRule rule = new DefaultAdjudicationRule();

    @Test
    void differenceUsesTwoTimesIntersectionOverTotal() {
        Agreement agreement = rule.difference("a,b", "b,c", RoundType.STRUCTURED);

        assertEquals(50.0, agreement.agreement(), 0.0001);
        assertEquals(50.0, agreement.difference(), 0.0001);
        assertFalse(agreement.items().isEmpty());
    }

    @Test
    void differenceParsesJsonArrays() {
        Agreement agreement = rule.difference(
                "[\"P1\",\"P2\",\"S(P1,P2)\"]",
                "[\"P1\",\"P2\"]",
                RoundType.STRUCTURED);

        assertEquals(80.0, agreement.agreement(), 0.0001);
        assertEquals(20.0, agreement.difference(), 0.0001);
        assertEquals(1, agreement.items().size());
    }

    @Test
    void differenceHandlesEmptyInput() {
        Agreement bothEmpty = rule.difference(null, "  ", RoundType.CUTTING);
        assertEquals(0.0, bothEmpty.agreement(), 0.0001);
        assertEquals(0.0, bothEmpty.difference(), 0.0001);
        assertTrue(bothEmpty.items().isEmpty());

        Agreement oneEmpty = rule.difference("a,b", "", RoundType.CUTTING);
        assertEquals(0.0, oneEmpty.agreement(), 0.0001);
        assertEquals(100.0, oneEmpty.difference(), 0.0001);
    }

    @Test
    void classifyProducesFourDifferenceTypes() {
        List<DiffItem> items = rule.classify(
                "SM,P1-P2,S(P1,P2),节点A->节点B",
                "SF,P1-P3,S(P2,P1),节点A->节点C",
                RoundType.STRUCTURED);

        Set<String> types = items.stream().map(DiffItem::type).collect(Collectors.toSet());
        assertTrue(types.contains("标签选择"));
        assertTrue(types.contains("标注边界"));
        assertTrue(types.contains("关系方向"));
        assertTrue(types.contains("图示结构"));
    }

    @Test
    void cuttingRoundMarksEveryDifferenceAsBoundary() {
        List<DiffItem> items = rule.classify("10,20", "10,30", RoundType.CUTTING);

        assertEquals(1, items.size());
        assertEquals("标注边界", items.get(0).type());
    }

    @Test
    void aboveEightyAcceptsRatioAndPercentage() {
        assertTrue(rule.aboveEighty(new Agreement(0.8, 0.2, List.of())));
        assertFalse(rule.aboveEighty(new Agreement(0.79, 0.21, List.of())));
        assertTrue(rule.aboveEighty(new Agreement(80.0, 20.0, List.of())));
        assertFalse(rule.aboveEighty(new Agreement(79.9, 20.1, List.of())));
        assertFalse(rule.aboveEighty(null));
    }

    @Test
    void fourPrinciplesPrefersAThenFallsBackToB() {
        List<DiffItem> conflicts = List.of(
                new DiffItem("标注边界", "P1", "10", "11", ""),
                new DiffItem("标注边界", "P2", null, "22", ""),
                new DiffItem("标注边界", "P3", "10", null, ""));

        assertEquals(List.of("10", "22"), rule.fourPrinciples(conflicts));
        assertTrue(rule.fourPrinciples(null).isEmpty());
    }

    @Test
    void finalVersionRequiresDecisionsReviewAndUnifiedCut() {
        AdjudicationRecord decision = new AdjudicationRecord(
                "d1", "t1", "doc1", RoundType.STRUCTURED, "r1", "c1",
                "标注边界", "P1", "10", "11", "认可甲", "10",
                "u1", LocalDateTime.now(), null, null, null, "理由", null);
        DiagramReview review = new DiagramReview(
                "v1", "t1", "doc1", "diagram1", "u1", LocalDateTime.now(), "通过", List.of());
        CutVersion cut = new CutVersion(
                "cut1", "t1", "doc1", "u1", RoundType.CUTTING, "r1",
                List.of("10", "20"), List.of("P1", "P2"), LocalDateTime.now());

        assertTrue(rule.checkFinalVersion(List.of(decision), List.of(review), cut).isEmpty());
        assertEquals(1, rule.checkFinalVersion(List.of(), List.of(review), cut).size());
        assertEquals(1, rule.checkFinalVersion(List.of(decision), List.of(), cut).size());
        assertEquals(1, rule.checkFinalVersion(List.of(decision), List.of(review), null).size());
    }

    @Test
    void finalVersionUsesLatestDiagramReviewAfterReturn() {
        AdjudicationRecord decision = new AdjudicationRecord(
                "d1", "t1", "doc1", RoundType.STRUCTURED, "r1", "c1",
                "标注边界", "P1", "10", "11", "认可甲", "10",
                "u1", LocalDateTime.now(), null, null, null, "理由", null);
        CutVersion cutVersion = new CutVersion(
                "cut1", "t1", "doc1", "u1", RoundType.CUTTING, "r1",
                List.of("10", "20"), List.of("P1", "P2"), LocalDateTime.now());
        DiagramReview passed = new DiagramReview(
                "v1", "t1", "doc1", "diagram1", "u1", LocalDateTime.of(2026, 1, 1, 8, 0),
                "通过", List.of());
        DiagramReview returned = new DiagramReview(
                "v2", "t1", "doc1", "diagram1", "u1", LocalDateTime.of(2026, 1, 1, 9, 0),
                "不通过", List.of("符号错误"));

        List<String> issues = rule.checkFinalVersion(
                List.of(decision), List.of(passed, returned), cutVersion);

        assertEquals(List.of("图示审查未通过"), issues);
    }

    @Test
    void finalVersionTreatsExpertSuspendedDecisionAsUndecided() {
        AdjudicationRecord suspended = new AdjudicationRecord(
                "d1", "t1", "doc1", RoundType.STRUCTURED, "r1", "c1",
                "标注边界", "P1", "10", "11", "提交专家", "专家裁定",
                "u1", LocalDateTime.now(), null, null, null, "等专家意见", null);
        DiagramReview review = new DiagramReview(
                "v1", "t1", "doc1", "diagram1", "u1", LocalDateTime.now(), "通过", List.of());
        CutVersion cut = new CutVersion(
                "cut1", "t1", "doc1", "u1", RoundType.CUTTING, "r1",
                List.of("10", "20"), List.of("P1", "P2"), LocalDateTime.now());

        List<String> issues = rule.checkFinalVersion(List.of(suspended), List.of(review), cut);

        assertTrue(issues.contains("存在未裁定的冲突"));
    }

    @Test
    void singleAnnotatorIsBelowTwoSubmissions() {
        assertTrue(rule.singleAnnotator(0));
        assertTrue(rule.singleAnnotator(1));
        assertFalse(rule.singleAnnotator(2));
    }
}
