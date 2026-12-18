package com.seii.legal.function.support;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 标注建议核心语义键（core_key v1）与最终提交内容解析工具。
 *
 * <p>规范来源：docs/design/ai-annotation-suggestion-metrics.md v1.2。
 * <ul>
 *   <li>切分：{@code CUT|start:end}，start/end 为数字且 start &lt; end。</li>
 *   <li>要素：{@code EL|anchor|type}，锚点优先 anchorStart/anchorEnd 区间，否则 segmentId；
 *       类型取 subtype（非空）或 type，去空白转大写。</li>
 *   <li>关系：{@code REL|TYPE(M1,M2)}，类型与成员去空白转大写，成员保持原顺序。</li>
 * </ul>
 */
public final class AiSuggestionKeys {

    public static final String ACTION_CUTTING = "CUTTING_ANNOTATE";
    public static final String ACTION_ELEMENT = "ELEMENT_ANNOTATE";
    public static final String ACTION_RELATION = "RELATION_ANNOTATE";
    public static final String ACTION_STRUCTURED = "STRUCTURED_ANNOTATE";

    private static final Pattern RELATION_EXPRESSION = Pattern.compile(
            "^\\s*([A-Za-z]+)\\s*[\\(（]\\s*(.*?)\\s*[\\)）]\\s*$");

    private AiSuggestionKeys() {
    }

    /** 归一化 AI 标注环节：STRUCTURED_ANNOTATE 归并为 ELEMENT_ANNOTATE。 */
    public static String normalizeAction(String rawAction) {
        if (rawAction == null || rawAction.isBlank()) {
            return null;
        }
        String action = rawAction.trim().toUpperCase(Locale.ROOT);
        if (ACTION_STRUCTURED.equals(action)) {
            return ACTION_ELEMENT;
        }
        if (ACTION_CUTTING.equals(action) || ACTION_ELEMENT.equals(action)
                || ACTION_RELATION.equals(action)) {
            return action;
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 切分
    // ------------------------------------------------------------------

    public static String cutCoreKey(Map<String, Object> content) {
        if (content == null) {
            return null;
        }
        Long start = longValue(content.get("start"));
        Long end = longValue(content.get("end"));
        if (start == null || end == null || start < 0 || end <= start) {
            return null;
        }
        return cutCoreKey(start, end);
    }

    public static String cutCoreKey(long start, long end) {
        if (start < 0 || end <= start) {
            return null;
        }
        return "CUT|" + start + ":" + end;
    }

    public static CutKey parseCutCore(String coreKey) {
        if (coreKey == null || !coreKey.startsWith("CUT|")) {
            return null;
        }
        String value = coreKey.substring(4).trim();
        int colon = value.indexOf(':');
        if (colon <= 0 || colon >= value.length() - 1) {
            return null;
        }
        Long start = longValue(value.substring(0, colon));
        Long end = longValue(value.substring(colon + 1));
        if (start == null || end == null || start < 0 || end <= start) {
            return null;
        }
        return new CutKey(start, end);
    }

    // ------------------------------------------------------------------
    // 要素
    // ------------------------------------------------------------------

    public static String elementCoreKey(Map<String, Object> content) {
        if (content == null) {
            return null;
        }
        Long anchorStart = longValue(content.get("anchorStart"));
        Long anchorEnd = longValue(content.get("anchorEnd"));
        String anchor;
        if (anchorStart != null && anchorEnd != null && anchorStart >= 0 && anchorEnd > anchorStart) {
            anchor = anchorStart + ":" + anchorEnd;
        } else {
            anchor = trimmed(content.get("segmentId"));
            if (anchor.isEmpty()) {
                anchor = trimmed(content.get("segmentID"));
            }
        }
        if (anchor.isEmpty()) {
            return null;
        }
        String type = normalizeElementType(firstNonBlank(content.get("subtype"), content.get("type")));
        if (type.isEmpty()) {
            return null;
        }
        return elementCoreKey(anchor, type);
    }

    public static String elementCoreKey(String anchor, String type) {
        String cleanAnchor = anchor == null ? "" : anchor.trim();
        String cleanType = normalizeElementType(type);
        if (cleanAnchor.isEmpty() || cleanType.isEmpty()) {
            return null;
        }
        return "EL|" + cleanAnchor + "|" + cleanType;
    }

    public static ElementKey parseElementCore(String coreKey) {
        if (coreKey == null || !coreKey.startsWith("EL|")) {
            return null;
        }
        String rest = coreKey.substring(3);
        int separator = rest.indexOf('|');
        if (separator <= 0 || separator >= rest.length() - 1) {
            return null;
        }
        String anchor = rest.substring(0, separator).trim();
        String type = normalizeElementType(rest.substring(separator + 1));
        if (anchor.isEmpty() || type.isEmpty()) {
            return null;
        }
        return new ElementKey(anchor, type);
    }

    /** 最终提交行（segments/pieces）的要素类型：subtype 非空优先，否则 type。 */
    public static String finalElementType(Map<String, Object> row) {
        if (row == null) {
            return "";
        }
        return normalizeElementType(firstNonBlank(row.get("subtype"), row.get("type")));
    }

    /** 最终提交行的全部可用锚点：段落 id（segmentId/id）与 start:end 区间。 */
    public static Set<String> finalElementAnchors(Map<String, Object> row) {
        Set<String> anchors = new LinkedHashSet<>();
        if (row == null) {
            return anchors;
        }
        String segmentId = trimmed(row.get("segmentId"));
        if (segmentId.isEmpty()) {
            segmentId = trimmed(row.get("id"));
        }
        if (!segmentId.isEmpty()) {
            anchors.add(segmentId);
        }
        Long start = longValue(row.get("start"));
        Long end = longValue(row.get("end"));
        if (start != null && end != null && start >= 0 && end > start) {
            anchors.add(start + ":" + end);
        }
        return anchors;
    }

    // ------------------------------------------------------------------
    // 关系
    // ------------------------------------------------------------------

    public static String relationCoreKey(Map<String, Object> content) {
        RelationKey key = relationKey(content, true);
        return key == null ? null : relationCore(key);
    }

    /**
     * 解析关系建议或最终提交关系行。
     *
     * @param requireAtLeastTwo 是否要求至少两个成员（AI 建议单元与最终关系均按至少 2 个成员处理）
     */
    public static RelationKey relationKey(Map<String, Object> relation, boolean requireAtLeastTwo) {
        if (relation == null) {
            return null;
        }
        String type = normalizeRelationType(relation.get("type"));
        List<String> members = normalizeMembers(relation.get("members"));
        if (type.isEmpty() || members.isEmpty()) {
            String expression = firstNonBlank(relation.get("formal"), relation.get("expression"));
            if (expression.isEmpty()) {
                expression = firstNonBlank(relation.get("canonical"), relation.get("text"));
            }
            RelationKey parsed = parseRelationExpression(expression);
            if (parsed != null) {
                if (type.isEmpty()) {
                    type = parsed.type();
                }
                if (members.isEmpty()) {
                    members = parsed.members();
                }
            }
        }
        if (type.isEmpty() || members.isEmpty()) {
            return null;
        }
        if (requireAtLeastTwo && members.size() < 2) {
            return null;
        }
        return new RelationKey(type, List.copyOf(members));
    }

    public static String relationCore(RelationKey key) {
        if (key == null || key.type().isEmpty() || key.members().isEmpty()) {
            return null;
        }
        return "REL|" + key.type() + "(" + String.join(",", key.members()) + ")";
    }

    public static RelationKey parseRelationCore(String coreKey) {
        if (coreKey == null || !coreKey.startsWith("REL|")) {
            return null;
        }
        return parseRelationExpression(coreKey.substring(4));
    }

    public static RelationKey parseRelationExpression(String expression) {
        if (expression == null || expression.isBlank()) {
            return null;
        }
        Matcher matcher = RELATION_EXPRESSION.matcher(expression.trim());
        if (!matcher.matches()) {
            return null;
        }
        String type = normalizeRelationType(matcher.group(1));
        List<String> members = splitMembers(matcher.group(2));
        if (type.isEmpty() || members.isEmpty()) {
            return null;
        }
        return new RelationKey(type, List.copyOf(members));
    }

    // ------------------------------------------------------------------
    // 通用解析
    // ------------------------------------------------------------------

    public static String normalizeRelationExpression(String raw) {
        RelationKey key = parseRelationExpression(raw);
        return key == null ? null : relationCore(key);
    }

    public static String normalizeElementType(Object raw) {
        if (raw == null) {
            return "";
        }
        return String.valueOf(raw).replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    public static String normalizeRelationType(Object raw) {
        if (raw == null) {
            return "";
        }
        return String.valueOf(raw).replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    private static List<String> normalizeMembers(Object rawMembers) {
        List<String> members = new ArrayList<>();
        if (rawMembers instanceof List<?> list) {
            for (Object item : list) {
                if (item == null) {
                    continue;
                }
                String member = String.valueOf(item).trim().toUpperCase(Locale.ROOT);
                if (!member.isEmpty()) {
                    members.add(member);
                }
            }
        } else if (rawMembers != null) {
            members.addAll(splitMembers(String.valueOf(rawMembers)));
        }
        return members;
    }

    private static List<String> splitMembers(String raw) {
        List<String> members = new ArrayList<>();
        if (raw == null) {
            return members;
        }
        for (String token : raw.split("[,，、;；\\s]+")) {
            String member = token.trim().toUpperCase(Locale.ROOT);
            if (!member.isEmpty()) {
                members.add(member);
            }
        }
        return members;
    }

    private static String firstNonBlank(Object first, Object second) {
        String left = trimmed(first);
        if (!left.isEmpty()) {
            return left;
        }
        return trimmed(second);
    }

    private static String trimmed(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    public static Long longValue(Object value) {
        if (value instanceof Number number) {
            double doubleValue = number.doubleValue();
            if (!Double.isFinite(doubleValue)) {
                return null;
            }
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException ignored) {
            try {
                double parsed = Double.parseDouble(text);
                if (!Double.isFinite(parsed)) {
                    return null;
                }
                return (long) parsed;
            } catch (NumberFormatException invalid) {
                return null;
            }
        }
    }

    public record CutKey(long start, long end) {
        public boolean exact(CutKey other) {
            return other != null && start == other.start && end == other.end;
        }

        public boolean intersects(CutKey other) {
            return other != null && start < other.end && end > other.start;
        }
    }

    public record ElementKey(String anchor, String type) {
    }

    public record RelationKey(String type, List<String> members) {
        public boolean sameMembers(RelationKey other) {
            return other != null && members.size() == other.members().size()
                    && members.containsAll(other.members());
        }

        public boolean sharesMember(RelationKey other) {
            if (other == null) {
                return false;
            }
            for (String member : members) {
                if (other.members().contains(member)) {
                    return true;
                }
            }
            return false;
        }
    }
}
