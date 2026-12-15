package com.seii.legal.function.support;

import com.seii.legal.function.support.AnnotationPayloadAdapter.AnnotationContent;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.Relation;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 把一次提交内容规范化为版本链快照：切分、要素、关系、图示。
 *
 * <p>提交与版本链落库共用同一份快照，避免“提交内容能看、版本表为空”的不一致，
 * 也避免审查/最终版本页面拿到临时图示 id。</p>
 */
public final class AnnotationVersionChainBuilder {

    private static final Set<String> PROPOSITION_TYPES = Set.of(
            "SF", "GF", "SM", "GM", "SM-C", "GM-L", "GM-I", "GM-U", "GM-M", "GM-O");

    private AnnotationVersionChainBuilder() {
    }

    public record Snapshot(
            List<String> cutPoints,
            List<String> paragraphIds,
            List<Element> elements,
            List<Relation> relations,
            DiagramTemplate diagram
    ) {
        public boolean diagramEmpty() {
            return diagram == null || diagram.empty();
        }
    }

    /** 图示模板：持久化图示由仓储在保存关系版本后生成。 */
    public record DiagramTemplate(List<String> nodes, List<String> edges, String layout) {
        public boolean empty() {
            return nodes.isEmpty() && edges.isEmpty();
        }
    }

    public static Snapshot build(AnnotationContent content, AnnotationPayloadAdapter adapter) {
        List<Map<String, Object>> rows = rowsOf(content);
        List<String> cutPoints = new ArrayList<>();
        List<String> paragraphIds = new ArrayList<>();
        List<Element> elements = new ArrayList<>();
        int offset = 0;
        for (int index = 0; index < rows.size(); index++) {
            Map<String, Object> row = rows.get(index);
            String text = stringOf(row.get("text"));
            Integer start = intOf(row.get("start"));
            Integer end = intOf(row.get("end"));
            int rowStart = start != null ? Math.max(0, start) : offset;
            int rowEnd = end != null ? Math.max(rowStart, end) : rowStart + text.length();
            String id = stringOf(row.get("id"));
            if (id.isBlank()) {
                id = "P" + (index + 1);
            }
            paragraphIds.add(id);
            offset = rowEnd;
            if (index + 1 < rows.size()) {
                cutPoints.add(String.valueOf(offset));
            }
            String type = stringOf(row.get("type")).trim();
            String reason = stringOf(row.get("reason")).trim();
            if (reason.isEmpty()) {
                reason = stringOf(row.get("cutReason")).trim();
            }
            elements.add(new Element(
                    id,
                    null,
                    null,
                    null,
                    type,
                    stringOf(row.get("subtype")).trim(),
                    index + 1,
                    rowStart,
                    rowEnd,
                    PROPOSITION_TYPES.contains(type),
                    stringOf(row.get("difficultQuestion")).trim(),
                    text,
                    reason));
        }
        return new Snapshot(
                cutPoints,
                paragraphIds,
                elements,
                relationsOf(content),
                diagramOf(content, adapter));
    }

    /** 图示内容是否为空：只有 id、没有节点/关系节点/边都视为空。 */
    public static boolean diagramEmpty(List<Map<String, Object>> diagram) {
        if (diagram == null || diagram.isEmpty()) {
            return true;
        }
        for (Map<String, Object> entry : diagram) {
            if (entry == null) {
                continue;
            }
            if (hasItems(entry.get("nodes")) || hasItems(entry.get("relNodes")) || hasItems(entry.get("edges"))) {
                return false;
            }
        }
        return true;
    }

    public static DiagramTemplate diagramOf(AnnotationContent content, AnnotationPayloadAdapter adapter) {
        List<String> nodes = new ArrayList<>();
        List<String> edges = new ArrayList<>();
        for (Map<String, Object> entry : content.diagram()) {
            if (entry == null) {
                continue;
            }
            appendNodeIds(entry.get("nodes"), nodes);
            appendNodeIds(entry.get("relNodes"), nodes);
            if (entry.get("edges") instanceof List<?> values) {
                for (Object value : values) {
                    if (value instanceof Map<?, ?> edge) {
                        String from = stringOf(edge.get("from"));
                        String to = stringOf(edge.get("to"));
                        if (!from.isBlank() && !to.isBlank()) {
                            edges.add(from + "->" + to);
                        }
                    }
                }
            }
        }
        return new DiagramTemplate(List.copyOf(new LinkedHashSet<>(nodes)),
                List.copyOf(new LinkedHashSet<>(edges)),
                adapter.listToJson(content.diagram()));
    }

    private static List<Map<String, Object>> rowsOf(AnnotationContent content) {
        if (content == null) {
            return List.of();
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        if (content.segments() != null) {
            rows.addAll(content.segments());
        }
        if (rows.isEmpty() && content.pieces() != null) {
            rows.addAll(content.pieces());
        }
        return rows;
    }

    private static List<Relation> relationsOf(AnnotationContent content) {
        List<Relation> relations = new ArrayList<>();
        if (content == null || content.relations() == null) {
            return relations;
        }
        for (int index = 0; index < content.relations().size(); index++) {
            Map<String, Object> relation = content.relations().get(index);
            if (relation == null) {
                continue;
            }
            String id = stringOf(relation.get("id"));
            if (id.isBlank()) {
                id = "R" + (index + 1);
            }
            List<String> members = new ArrayList<>();
            if (relation.get("members") instanceof List<?> values) {
                for (Object value : values) {
                    String member = stringOf(value).trim();
                    if (!member.isEmpty()) {
                        members.add(member);
                    }
                }
            }
            relations.add(new Relation(
                    id,
                    null,
                    id,
                    stringOf(relation.get("type")).trim(),
                    members,
                    stringOf(relation.get("direction")).trim(),
                    stringOf(relation.get("formal")).trim(),
                    intOf(relation.get("nestingLevel")) == null ? 0 : intOf(relation.get("nestingLevel"))));
        }
        return relations;
    }

    private static void appendNodeIds(Object source, List<String> target) {
        if (source instanceof List<?> values) {
            for (Object value : values) {
                if (value instanceof Map<?, ?> node) {
                    String id = stringOf(node.get("id")).trim();
                    if (!id.isEmpty()) {
                        target.add(id);
                    }
                }
            }
        }
    }

    private static boolean hasItems(Object value) {
        return value instanceof List<?> list && !list.isEmpty();
    }

    private static Integer intOf(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String stringOf(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
