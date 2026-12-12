package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.Proposition;
import com.seii.legal.data.entity.Relation;
import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultRelationRuleTest {

    private final DefaultRelationRule rule = new DefaultRelationRule();

    @Test
    void classifyDetectsIdentityAttackMatchCompositeAndSupport() {
        assertEquals("I", rule.classify(proposition("P1", "依法成立的合同自成立时生效", "GM"),
                proposition("P9", "依法成立的合同自成立时生效。", "GM"), "v1.2"));
        assertEquals("A", rule.classify(proposition("P1", "被告应当承担违约责任", "SM"),
                proposition("P2", "被告不应承担违约责任", "SM"), "v1.2"));
        assertEquals("M", rule.classify(proposition("P1", "甲公司应当支付货款", "SM"),
                proposition("P2", "当事人应当支付价款", "GM"), "v1.2"));
        assertEquals("J", rule.classify(proposition("P1", "甲公司交付货物", "SF"),
                proposition("P2", "乙公司支付货款并且验收", "SF"), "v1.2"));
        assertEquals("S", rule.classify(proposition("P1", "甲公司交付货物", "SF"),
                proposition("P2", "天空呈现蓝色", "GF"), "v1.2"));
    }

    @Test
    void nextStepFollowsSupportCompositeMatchIdentityAttack() {
        assertEquals("S", rule.nextStep(List.of()));
        assertEquals("J", rule.nextStep(List.of(relation("R1", "S", List.of("P1", "P2")))));
        assertEquals("M", rule.nextStep(List.of(
                relation("R1", "S", List.of("P1", "P2")),
                relation("R2", "J", List.of("P1", "P2", "P3")))));
        assertEquals("I", rule.nextStep(List.of(
                relation("R1", "S", List.of("P1", "P2")),
                relation("R2", "J", List.of("P1", "P2", "P3")),
                relation("R3", "M", List.of("P4", "P5")))));
        assertEquals("A", rule.nextStep(List.of(
                relation("R1", "S", List.of("P1", "P2")),
                relation("R2", "J", List.of("P1", "P2", "P3")),
                relation("R3", "M", List.of("P4", "P5")),
                relation("R4", "I", List.of("P6", "P7")))));
        assertEquals("DONE", rule.nextStep(List.of(
                relation("R1", "S", List.of("P1", "P2")),
                relation("R2", "J", List.of("P1", "P2", "P3")),
                relation("R3", "M", List.of("P4", "P5")),
                relation("R4", "I", List.of("P6", "P7")),
                relation("R5", "A", List.of("P8", "P9")))));
    }

    @Test
    void sortCompositeUsesNumericSuffix() {
        assertEquals(List.of("P1", "P2", "P10"), rule.sortComposite(List.of("P10", "P2", "P1")));
    }

    @Test
    void directionsRenderFromAndTo() {
        assertEquals("P1->P2", rule.matchDirection(proposition("P1", "甲", "SM"),
                proposition("P2", "乙", "GM")));
        assertEquals("P8->P9", rule.attackDirection(proposition("P8", "甲", "SM"),
                proposition("P9", "乙", "SM")));
    }

    @Test
    void isValidNestingChecksBracketsAndRelationTypes() {
        assertTrue(rule.isValidNesting(""));
        assertTrue(rule.isValidNesting("S(P1, P2)"));
        assertTrue(rule.isValidNesting("S(J(P1, P2), P3)"));
        assertTrue(rule.isValidNesting("M(J(P1, P2), P3)"));
        assertTrue(rule.isValidNesting("J(M(P1, P2), P3)"));
        assertTrue(rule.isValidNesting("A(P1, S(P2, P3))"));
        assertFalse(rule.isValidNesting("J(P1, A(P2, P3))"));
        assertFalse(rule.isValidNesting("J(P1, S(P2, P3))"));
        assertFalse(rule.isValidNesting("S(P1, A(P2, P3))"));
        assertFalse(rule.isValidNesting("I(S(P1, P2), P3)"));
        assertFalse(rule.isValidNesting("S(P1)"));
        assertFalse(rule.isValidNesting("A(S(P1, P2), P3)"));
        assertFalse(rule.isValidNesting("J(P1, A(P2, P3)))"));
        assertFalse(rule.isValidNesting("（P1]"));
        assertFalse(rule.isValidNesting("J(P1, P2"));
    }

    @Test
    void findIsolatedReturnsPropositionsOutsideRelations() {
        List<Relation> relations = List.of(relation("R1", "S", List.of("P1", "P2")));
        assertEquals(List.of("P3"), rule.findIsolated(relations, List.of("P1", "P2", "P3")));
    }

    @Test
    void compareRelationsCountsDirection() {
        Relation left = relation("R1", "S", List.of("P1", "P2"), "P1->P2");
        Relation right = relation("R2", "S", List.of("P2", "P1"), "P2->P1");
        Agreement same = rule.compareRelations(List.of(left), List.of(left));
        assertEquals(1.0, same.agreement(), 1.0e-9);
        Agreement different = rule.compareRelations(List.of(left), List.of(right));
        assertEquals(0.0, different.agreement(), 1.0e-9);
        assertEquals("关系方向", different.items().get(0).type());
    }

    private Proposition proposition(String id, String content, String type) {
        return new Proposition(id, "element", content, type, null);
    }

    private Relation relation(String id, String type, List<String> members) {
        return relation(id, type, members, "");
    }

    private Relation relation(String id, String type, List<String> members, String direction) {
        return new Relation(id, "elementVersion", id, type, members, direction, type + members, 0);
    }
}
