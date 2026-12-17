package com.seii.legal.function.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 论证图示生成器：图示是要素/关系的可视化，不是第三份独立标注数据。
 * 结构永远由最终要素和关系推导；历史提交里的图示只作为节点坐标的布局提示。
 */
public final class DiagramComposer {

    private static final Set<String> PROPOSITION_TYPES = Set.of(
            "SF", "GF", "SM", "GM", "SM-C", "GM-L", "GM-I", "GM-U", "GM-M", "GM-O");
    private static final int COLUMNS = 3;
    private static final int START_X = 150;
    private static final int START_Y = 120;
    private static final int GAP_X = 250;
    private static final int GAP_Y = 170;

    private DiagramComposer() {
    }

    public static List<Map<String, Object>> compose(
            List<Map<String, Object>> segments,
            List<Map<String, Object>> relations,
            List<Map<String, Object>> layoutHint) {
        List<Map<String, Object>> propositions = new ArrayList<>();
        for (Map<String, Object> segment : safe(segments)) {
            if (segment == null) {
                continue;
            }
            String type = string(segment.get("type")).trim();
            if (!PROPOSITION_TYPES.contains(type)) {
                continue;
            }
            propositions.add(segment);
        }

        Map<String, Map<String, Object>> hintNodes = hintNodes(layoutHint);
        Map<String, Map<String, Object>> hintRelations = hintRelationNodes(layoutHint);
        List<Map<String, Object>> nodes = new ArrayList<>();
        Map<String, Map<String, Object>> position = new LinkedHashMap<>();
        for (int index = 0; index < propositions.size(); index++) {
            Map<String, Object> segment = propositions.get(index);
            String id = string(segment.get("id"));
            Map<String, Object> hint = hintNodes.get(id);
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", id);
            node.put("type", string(segment.get("type")));
            node.put("x", hint == null ? START_X + (index % COLUMNS) * GAP_X : number(hint.get("x")));
            node.put("y", hint == null ? START_Y + (index / COLUMNS) * GAP_Y : number(hint.get("y")));
            nodes.add(node);
            position.put(id, node);
        }

        List<Map<String, Object>> relNodes = new ArrayList<>();
        List<Map<String, Object>> edges = new ArrayList<>();
        for (Map<String, Object> relation : safe(relations)) {
            if (relation == null) {
                continue;
            }
            String relId = string(relation.get("id")).trim();
            String type = string(relation.get("type")).trim();
            List<String> members = members(relation);
            if (relId.isBlank() || type.isBlank() || members.isEmpty()) {
                continue;
            }
            Map<String, Object> hint = hintRelations.get(relId);
            double x = 0;
            double y = 0;
            int count = 0;
            for (String member : members) {
                Map<String, Object> memberNode = position.get(member);
                if (memberNode != null) {
                    x += number(memberNode.get("x"));
                    y += number(memberNode.get("y"));
                    count++;
                }
            }
            Map<String, Object> relNode = new LinkedHashMap<>();
            relNode.put("id", relId);
            relNode.put("type", type);
            relNode.put("kind", kindOf(type));
            relNode.put("x", hint == null ? (count == 0 ? START_X : Math.round(x / count)) : number(hint.get("x")));
            relNode.put("y", hint == null ? (count == 0 ? START_Y : Math.round(y / count) - 58) : number(hint.get("y")));
            relNodes.add(relNode);

            Set<String> unique = new LinkedHashSet<>(members);
            for (String member : unique) {
                if (!position.containsKey(member)) {
                    continue;
                }
                Map<String, Object> edge = new LinkedHashMap<>();
                edge.put("from", member);
                edge.put("to", relId);
                edge.put("type", type);
                edge.put("arrow", false);
                edges.add(edge);
            }
            if (List.of("S", "A", "M").contains(type) && members.size() >= 2
                    && position.containsKey(members.get(1))) {
                Map<String, Object> arrow = new LinkedHashMap<>();
                arrow.put("from", relId);
                arrow.put("to", members.get(1));
                arrow.put("type", type);
                arrow.put("arrow", true);
                edges.add(arrow);
            }
        }

        Map<String, Object> diagram = new LinkedHashMap<>();
        diagram.put("id", "final-diagram");
        diagram.put("title", "最终论证图示");
        // 当前组合结果使用的已是新版卡片坐标体系，显式标记避免前端按旧版 170px 坐标再次放大
        diagram.put("layoutVersion", 2);
        diagram.put("nodes", nodes);
        diagram.put("relNodes", relNodes);
        diagram.put("edges", edges);
        return List.of(diagram);
    }

    private static Map<String, Map<String, Object>> hintNodes(List<Map<String, Object>> hint) {
        Map<String, Map<String, Object>> nodes = new LinkedHashMap<>();
        for (Map<String, Object> entry : safe(hint)) {
            if (entry == null) {
                continue;
            }
            if (entry.get("nodes") instanceof List<?> values) {
                for (Object value : values) {
                    if (value instanceof Map<?, ?> node) {
                        Map<String, Object> map = cast(node);
                        nodes.putIfAbsent(string(map.get("id")), map);
                    }
                }
            }
        }
        return nodes;
    }

    private static Map<String, Map<String, Object>> hintRelationNodes(List<Map<String, Object>> hint) {
        Map<String, Map<String, Object>> nodes = new LinkedHashMap<>();
        for (Map<String, Object> entry : safe(hint)) {
            if (entry == null) {
                continue;
            }
            if (entry.get("relNodes") instanceof List<?> values) {
                for (Object value : values) {
                    if (value instanceof Map<?, ?> node) {
                        Map<String, Object> map = cast(node);
                        nodes.putIfAbsent(string(map.get("id")), map);
                    }
                }
            }
        }
        return nodes;
    }

    private static List<String> members(Map<String, Object> relation) {
        List<String> members = new ArrayList<>();
        if (relation.get("members") instanceof List<?> values) {
            for (Object value : values) {
                String member = string(value).trim();
                if (!member.isEmpty()) {
                    members.add(member);
                }
            }
        }
        return members;
    }

    private static String kindOf(String type) {
        return switch (type) {
            case "S" -> "support";
            case "A" -> "attack";
            default -> "plus";
        };
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> source) {
        return (Map<String, Object>) source;
    }

    private static List<Map<String, Object>> safe(List<Map<String, Object>> value) {
        return value == null ? List.of() : value;
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static double number(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return value == null ? 0 : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
