package com.seii.legal.rule.impl;

import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.DiffItem;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.rule.annotation.DiagramRule;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class DefaultDiagramRule implements DiagramRule {

    private static final int COLUMNS = 3;
    private static final int START_X = 120;
    private static final int START_Y = 120;
    private static final int COLUMN_GAP = 220;
    private static final int ROW_GAP = 160;
    private static final int RELATION_OFFSET = 50;

    public DefaultDiagramRule() {
    }

    @Override
    public Diagram generate(List<Relation> relations) {
        DiagramLayout layout = layout(relations);
        List<String> nodes = new ArrayList<>();
        for (DiagramNode node : layout.nodes()) {
            nodes.add(node.nodeId() + "|" + node.type());
        }
        List<String> edges = new ArrayList<>();
        for (DiagramEdge edge : layout.edges()) {
            edges.add(edge.from() + "|" + edge.to() + "|" + edge.direction());
        }
        StringBuilder layoutText = new StringBuilder();
        for (DiagramNode node : layout.nodes()) {
            if (layoutText.length() > 0) {
                layoutText.append(';');
            }
            layoutText.append(node.nodeId()).append('@').append(node.x()).append(',').append(node.y());
        }
        return new Diagram(null, null, nodes, edges, layoutText.toString(), 1, "PENDING", null, null);
    }

    @Override
    public String symbol(String relationType) {
        String type = relationType == null ? "" : relationType.trim();
        return switch (type) {
            case "A" -> "○";
            case "J", "M" -> "⊕";
            case "I" -> "/";
            default -> "●";
        };
    }

    @Override
    public DiagramLayout layout(List<Relation> relations) {
        List<Relation> values = relations == null ? List.of() : relations;
        Map<String, Relation> byId = new LinkedHashMap<>();
        Set<String> relationIds = new LinkedHashSet<>();
        for (int i = 0; i < values.size(); i++) {
            Relation relation = values.get(i);
            if (relation == null) {
                continue;
            }
            String id = relationNodeId(relation, i);
            relationIds.add(id);
            byId.put(id, relation);
        }
        List<String> propositionIds = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Relation relation : values) {
            if (relation == null || relation.elementIds() == null) {
                continue;
            }
            for (String member : relation.elementIds()) {
                if (member != null && !relationIds.contains(member) && seen.add(member)) {
                    propositionIds.add(member);
                }
            }
        }
        Map<String, int[]> positions = new LinkedHashMap<>();
        for (int i = 0; i < propositionIds.size(); i++) {
            positions.put(propositionIds.get(i), new int[]{
                    START_X + (i % COLUMNS) * COLUMN_GAP,
                    START_Y + (i / COLUMNS) * ROW_GAP
            });
        }
        Set<String> placed = new LinkedHashSet<>();
        Set<String> visiting = new LinkedHashSet<>();
        for (int i = 0; i < values.size(); i++) {
            Relation relation = values.get(i);
            if (relation != null) {
                placeRelation(relationNodeId(relation, i), byId, positions, placed, visiting);
            }
        }
        List<DiagramNode> nodes = new ArrayList<>();
        for (String propositionId : propositionIds) {
            int[] position = positions.get(propositionId);
            nodes.add(new DiagramNode(propositionId, "proposition", position[0], position[1]));
        }
        for (int i = 0; i < values.size(); i++) {
            Relation relation = values.get(i);
            if (relation == null) {
                continue;
            }
            String id = relationNodeId(relation, i);
            int[] position = positions.getOrDefault(id, new int[]{START_X, START_Y});
            nodes.add(new DiagramNode(id, kind(relation.type()), position[0], position[1]));
        }
        List<DiagramEdge> edges = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            Relation relation = values.get(i);
            if (relation == null || relation.elementIds() == null) {
                continue;
            }
            String id = relationNodeId(relation, i);
            String symbol = symbol(relation.type());
            for (String member : relation.elementIds()) {
                if (member != null) {
                    edges.add(new DiagramEdge(member, id, symbol, "none"));
                }
            }
            if (isBinary(relation.type()) && relation.elementIds().size() >= 2
                    && relation.elementIds().get(1) != null) {
                edges.add(new DiagramEdge(id, relation.elementIds().get(1), symbol, "forward"));
            }
        }
        return new DiagramLayout(nodes, edges);
    }

    @Override
    public List<String> checkConsistency(Diagram diagram, List<Relation> relations) {
        List<String> errors = new ArrayList<>();
        if (diagram == null) {
            errors.add("图示为空");
            return errors;
        }
        DiagramLayout expected = layout(relations);
        Map<String, String> expectedNodes = new LinkedHashMap<>();
        for (DiagramNode node : expected.nodes()) {
            expectedNodes.put(node.nodeId(), node.type());
        }
        Map<String, String> actualNodes = new LinkedHashMap<>();
        if (diagram.nodes() != null) {
            for (String raw : diagram.nodes()) {
                String value = raw == null ? "" : raw.trim();
                if (value.isEmpty()) {
                    continue;
                }
                String id = value;
                String type = "";
                int bar = value.indexOf('|');
                if (bar >= 0) {
                    id = value.substring(0, bar).trim();
                    type = value.substring(bar + 1).trim();
                }
                String previous = actualNodes.putIfAbsent(id, type);
                if (previous != null) {
                    addError(errors, "重复节点：" + id);
                }
            }
        }
        for (Map.Entry<String, String> entry : expectedNodes.entrySet()) {
            if (!actualNodes.containsKey(entry.getKey())) {
                addError(errors, "遗漏节点：" + entry.getKey());
                continue;
            }
            String actualType = actualNodes.get(entry.getKey());
            if (!actualType.isBlank() && !entry.getValue().equals(actualType)) {
                addError(errors, "符号错误：" + entry.getKey() + " 应为 " + entry.getValue() + "，实际 " + actualType);
            }
        }
        for (String id : actualNodes.keySet()) {
            if (!expectedNodes.containsKey(id)) {
                addError(errors, "多余节点：" + id);
            }
        }
        Map<String, String> expectedEdges = new LinkedHashMap<>();
        for (DiagramEdge edge : expected.edges()) {
            expectedEdges.put(edge.from() + "|" + edge.to(), edge.direction());
        }
        Map<String, String> actualEdges = new LinkedHashMap<>();
        if (diagram.edges() != null) {
            for (String raw : diagram.edges()) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                String[] parts = parseEdge(raw.trim());
                if (parts[0].isEmpty() || parts[1].isEmpty()) {
                    continue;
                }
                actualEdges.putIfAbsent(parts[0] + "|" + parts[1], parts[2]);
            }
        }
        for (Map.Entry<String, String> entry : expectedEdges.entrySet()) {
            if (!actualEdges.containsKey(entry.getKey())) {
                addError(errors, "遗漏边：" + entry.getKey().replace('|', '>'));
                continue;
            }
            String actualDirection = actualEdges.get(entry.getKey());
            if (isDirection(actualDirection) && isDirection(entry.getValue())
                    && !actualDirection.equals(entry.getValue())) {
                addError(errors, "错误刻画：" + entry.getKey().replace('|', '>')
                        + " 方向应为 " + entry.getValue() + "，实际 " + actualDirection);
            }
        }
        for (String key : actualEdges.keySet()) {
            if (!expectedEdges.containsKey(key)) {
                addError(errors, "多余边：" + key.replace('|', '>'));
            }
        }
        return errors;
    }

    @Override
    public Agreement compareDiagrams(Diagram a, Diagram b) {
        Set<String> nodesA = new LinkedHashSet<>();
        Set<String> nodesB = new LinkedHashSet<>();
        Set<String> edgesA = new LinkedHashSet<>();
        Set<String> edgesB = new LinkedHashSet<>();
        if (a != null && a.nodes() != null) {
            for (String node : a.nodes()) {
                if (node != null && !node.isBlank()) {
                    nodesA.add(node.trim());
                }
            }
        }
        if (b != null && b.nodes() != null) {
            for (String node : b.nodes()) {
                if (node != null && !node.isBlank()) {
                    nodesB.add(node.trim());
                }
            }
        }
        if (a != null && a.edges() != null) {
            for (String edge : a.edges()) {
                if (edge != null && !edge.isBlank()) {
                    edgesA.add(edge.trim());
                }
            }
        }
        if (b != null && b.edges() != null) {
            for (String edge : b.edges()) {
                if (edge != null && !edge.isBlank()) {
                    edgesB.add(edge.trim());
                }
            }
        }
        int total = nodesA.size() + nodesB.size() + edgesA.size() + edgesB.size();
        int matched = intersection(nodesA, nodesB) + intersection(edgesA, edgesB);
        double agreement = total == 0 ? 0.0 : (2.0 * matched) / total;
        double difference = 1.0 - agreement;
        List<DiffItem> items = new ArrayList<>();
        if (total == 0) {
            items.add(new DiffItem("无数据", "图示", "", "", "两人都没有图示结果"));
            return new Agreement(agreement, difference, items);
        }
        for (String node : nodesA) {
            if (!nodesB.contains(node)) {
                items.add(new DiffItem("图示结构", "节点", node, "", "仅甲图示"));
            }
        }
        for (String node : nodesB) {
            if (!nodesA.contains(node)) {
                items.add(new DiffItem("图示结构", "节点", "", node, "仅乙图示"));
            }
        }
        for (String edge : edgesA) {
            if (!edgesB.contains(edge)) {
                items.add(new DiffItem("图示结构", "边", edge, "", "仅甲图示"));
            }
        }
        for (String edge : edgesB) {
            if (!edgesA.contains(edge)) {
                items.add(new DiffItem("图示结构", "边", "", edge, "仅乙图示"));
            }
        }
        return new Agreement(agreement, difference, items);
    }

    private void placeRelation(String id, Map<String, Relation> byId, Map<String, int[]> positions,
                               Set<String> placed, Set<String> visiting) {
        if (id == null || placed.contains(id)) {
            return;
        }
        Relation relation = byId.get(id);
        if (relation == null || !visiting.add(id)) {
            return;
        }
        List<int[]> coordinates = new ArrayList<>();
        if (relation.elementIds() != null) {
            for (String member : relation.elementIds()) {
                if (member == null) {
                    continue;
                }
                int[] position = positions.get(member);
                if (position == null && byId.containsKey(member)) {
                    placeRelation(member, byId, positions, placed, visiting);
                    position = positions.get(member);
                }
                if (position != null) {
                    coordinates.add(position);
                }
            }
        }
        int x = START_X;
        int y = START_Y;
        if (!coordinates.isEmpty()) {
            long sumX = 0;
            long sumY = 0;
            for (int[] coordinate : coordinates) {
                sumX += coordinate[0];
                sumY += coordinate[1];
            }
            x = (int) Math.round((double) sumX / coordinates.size());
            y = (int) Math.round((double) sumY / coordinates.size()) - RELATION_OFFSET;
        }
        positions.put(id, new int[]{x, y});
        placed.add(id);
        visiting.remove(id);
    }

    private String relationNodeId(Relation relation, int index) {
        if (relation.relationId() != null && !relation.relationId().isBlank()) {
            return relation.relationId();
        }
        return "rn" + (index + 1);
    }

    private String kind(String relationType) {
        String type = relationType == null ? "" : relationType.trim();
        return switch (type) {
            case "A" -> "attack";
            case "J", "M" -> "plus";
            case "I" -> "slash";
            default -> "support";
        };
    }

    private boolean isBinary(String relationType) {
        String type = relationType == null ? "" : relationType.trim();
        return "S".equals(type) || "A".equals(type) || "M".equals(type);
    }

    private String[] parseEdge(String value) {
        int first = value.indexOf('|');
        if (first >= 0) {
            int second = value.indexOf('|', first + 1);
            if (second >= 0) {
                int third = value.indexOf('|', second + 1);
                String from = value.substring(0, first).trim();
                String to = value.substring(first + 1, second).trim();
                String direction = third >= 0
                        ? value.substring(third + 1).trim()
                        : value.substring(second + 1).trim();
                return new String[]{from, to, direction};
            }
            return new String[]{value.substring(0, first).trim(), value.substring(first + 1).trim(), ""};
        }
        int arrow = value.indexOf("->");
        if (arrow >= 0) {
            return new String[]{value.substring(0, arrow).trim(), value.substring(arrow + 2).trim(), ""};
        }
        return new String[]{value, "", ""};
    }

    private boolean isDirection(String value) {
        return "forward".equals(value) || "reverse".equals(value) || "none".equals(value);
    }

    private int intersection(Set<String> left, Set<String> right) {
        int count = 0;
        for (String value : left) {
            if (right.contains(value)) {
                count++;
            }
        }
        return count;
    }

    private void addError(List<String> errors, String message) {
        if (!errors.contains(message)) {
            errors.add(message);
        }
    }
}
