package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.rule.annotation.DiagramRule.DiagramLayout;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultDiagramRuleTest {

    private final DefaultDiagramRule rule = new DefaultDiagramRule();

    @Test
    void symbolMapsRelationTypes() {
        assertEquals("●", rule.symbol("S"));
        assertEquals("○", rule.symbol("A"));
        assertEquals("⊕", rule.symbol("J"));
        assertEquals("⊕", rule.symbol("M"));
        assertEquals("/", rule.symbol("I"));
    }

    @Test
    void layoutCreatesPropositionAndRelationNodes() {
        DiagramLayout layout = rule.layout(List.of(supportRelation()));
        assertEquals(3, layout.nodes().size());
        assertTrue(layout.nodes().stream().anyMatch(node -> node.nodeId().equals("P1")
                && node.type().equals("proposition")));
        assertTrue(layout.nodes().stream().anyMatch(node -> node.nodeId().equals("R1")
                && node.type().equals("support")));
        assertTrue(layout.edges().stream().anyMatch(edge -> edge.from().equals("P1")
                && edge.to().equals("R1") && edge.direction().equals("none")));
        assertTrue(layout.edges().stream().anyMatch(edge -> edge.from().equals("R1")
                && edge.to().equals("P2") && edge.direction().equals("forward")));
    }

    @Test
    void generateProducesConsistentDiagram() {
        List<Relation> relations = List.of(supportRelation());
        Diagram diagram = rule.generate(relations);
        assertTrue(diagram.nodes().contains("P1|proposition"));
        assertTrue(diagram.nodes().contains("R1|support"));
        assertTrue(diagram.edges().contains("P1|R1|none"));
        assertTrue(rule.checkConsistency(diagram, relations).isEmpty());
    }

    @Test
    void checkConsistencyReportsMissingWrongAndExtraStructure() {
        List<Relation> relations = List.of(supportRelation());
        Diagram diagram = rule.generate(relations);
        List<String> missingNodes = new ArrayList<>(diagram.nodes());
        missingNodes.remove("R1|support");
        List<String> missingErrors = rule.checkConsistency(
                new Diagram("d", "rv", missingNodes, diagram.edges(), diagram.layout(), 1, "PENDING", null, null),
                relations);
        assertTrue(missingErrors.contains("遗漏节点：R1"));
        List<String> wrongNodes = new ArrayList<>(diagram.nodes());
        wrongNodes.replaceAll(node -> node.equals("R1|support") ? "R1|attack" : node);
        List<String> wrongErrors = rule.checkConsistency(
                new Diagram("d", "rv", wrongNodes, diagram.edges(), diagram.layout(), 1, "PENDING", null, null),
                relations);
        assertTrue(wrongErrors.stream().anyMatch(error -> error.startsWith("符号错误：R1")));
        List<String> extraNodes = new ArrayList<>(diagram.nodes());
        extraNodes.add("P9|proposition");
        List<String> extraErrors = rule.checkConsistency(
                new Diagram("d", "rv", extraNodes, diagram.edges(), diagram.layout(), 1, "PENDING", null, null),
                relations);
        assertTrue(extraErrors.contains("多余节点：P9"));
        assertFalse(rule.checkConsistency(null, relations).isEmpty());
    }

    @Test
    void compareDiagramsUsesNodeAndEdgeStructure() {
        List<Relation> relations = List.of(supportRelation());
        Diagram first = rule.generate(relations);
        Diagram second = rule.generate(relations);
        Agreement same = rule.compareDiagrams(first, second);
        assertEquals(1.0, same.agreement(), 1.0e-9);
        assertEquals(0.0, same.difference(), 1.0e-9);
        Diagram reduced = new Diagram("d", "rv", List.of("P1|proposition"), List.of(), "", 1, "PENDING", null, null);
        Agreement different = rule.compareDiagrams(first, reduced);
        assertTrue(different.agreement() < 1.0);
        assertFalse(different.items().isEmpty());
        assertEquals("无数据", rule.compareDiagrams(null, null).items().get(0).type());
    }

    private Relation supportRelation() {
        return new Relation("R1", "elementVersion", "R1", "S", List.of("P1", "P2"),
                "P1->P2", "S(P1, P2)", 0);
    }
}
