package com.seii.legal.rule.impl;

import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.DiffItem;
import com.seii.legal.data.entity.Proposition;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.rule.annotation.RelationRule;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class DefaultRelationRule implements RelationRule {

    private static final String[] OPPOSITION_WORDS = {
            "但是", "然而", "相反", "反驳", "不成立", "不能成立", "不应", "不予支持", "不应支持",
            "错误", "异议", "不同意", "否定", "缺乏依据", "不足以", "自相矛盾", "不能采信"
    };
    private static final String[] CONJUNCTION_WORDS = {
            "并且", "同时", "以及", "此外", "不仅", "而且", "又", "且"
    };
    private static final Set<String> STOP_TERMS = Set.of(
            "的", "了", "是", "在", "和", "与", "及", "或", "对", "为", "有",
            "不", "应", "当", "可", "以", "之", "其", "该", "本", "中", "上", "下"
    );

    public DefaultRelationRule() {
    }

    @Override
    public String classify(Proposition a, Proposition b, String guideVersion) {
        if (a == null || b == null) {
            return "S";
        }
        if (isSame(a, b)) {
            return "I";
        }
        String left = normalize(a.content());
        String right = normalize(b.content());
        if (opposes(left, right)) {
            return "A";
        }
        if (isGeneralType(a.type()) != isGeneralType(b.type())
                && isIndividualType(a.type()) != isIndividualType(b.type())
                && shareTerm(left, right)) {
            return "M";
        }
        if (sameBaseType(a.type(), b.type())
                && (containsAny(left, CONJUNCTION_WORDS) || containsAny(right, CONJUNCTION_WORDS))) {
            return "J";
        }
        return "S";
    }

    @Override
    public String nextStep(List<Relation> existing) {
        Set<String> types = new LinkedHashSet<>();
        if (existing != null) {
            for (Relation relation : existing) {
                if (relation != null && relation.type() != null) {
                    types.add(relation.type().trim());
                }
            }
        }
        String[] order = {"S", "J", "M", "I", "A"};
        for (String type : order) {
            if (!types.contains(type)) {
                return type;
            }
        }
        return "DONE";
    }

    @Override
    public List<String> sortComposite(List<String> propositionIds) {
        List<String> result = new ArrayList<>();
        if (propositionIds == null) {
            return result;
        }
        result.addAll(propositionIds);
        result.sort((left, right) -> {
            int numberLeft = suffixNumber(left);
            int numberRight = suffixNumber(right);
            if (numberLeft >= 0 && numberRight >= 0) {
                int compared = Integer.compare(numberLeft, numberRight);
                if (compared != 0) {
                    return compared;
                }
            } else if (numberLeft >= 0) {
                return -1;
            } else if (numberRight >= 0) {
                return 1;
            }
            return String.valueOf(left).compareTo(String.valueOf(right));
        });
        return result;
    }

    @Override
    public String matchDirection(Proposition individual, Proposition general) {
        String from = propositionId(individual, "individual");
        String to = propositionId(general, "general");
        return from + "->" + to;
    }

    @Override
    public String attackDirection(Proposition attacker, Proposition target) {
        String from = propositionId(attacker, "attacker");
        String to = propositionId(target, "target");
        return from + "->" + to;
    }

    @Override
    public boolean isSame(Proposition a, Proposition b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.propositionId() != null && !a.propositionId().isBlank()
                && a.propositionId().equals(b.propositionId())) {
            return true;
        }
        String left = normalize(a.content());
        String right = normalize(b.content());
        if (left.isEmpty() || right.isEmpty()) {
            return false;
        }
        if (left.equals(right)) {
            return true;
        }
        String shorter = left.length() <= right.length() ? left : right;
        String longer = left.length() <= right.length() ? right : left;
        return longer.contains(shorter) && shorter.length() >= longer.length() * 0.6;
    }

    @Override
    public boolean isValidNesting(String expression) {
        if (expression == null || expression.isBlank()) {
            return true;
        }
        String normalized = expression
                .replace('（', '(')
                .replace('）', ')')
                .replace('，', ',')
                .replace('[', '(')
                .replace('【', '(')
                .replace('{', '(')
                .replace(']', ')')
                .replace('】', ')')
                .replace('}', ')')
                .replaceAll("\\s+", "");
        int[] index = {0};
        NestingNode root = parseNesting(normalized, index);
        return root != null && index[0] == normalized.length() && validNesting(root);
    }

    private NestingNode parseNesting(String expression, int[] index) {
        int start = index[0];
        while (index[0] < expression.length()) {
            char c = expression.charAt(index[0]);
            if (c == '(' || c == ')' || c == ',') {
                break;
            }
            index[0]++;
        }
        String token = expression.substring(start, index[0]);
        if (token.isEmpty()) {
            return null;
        }
        if (index[0] >= expression.length() || expression.charAt(index[0]) != '(') {
            return new NestingNode(token, List.of());
        }
        index[0]++;
        List<NestingNode> children = new ArrayList<>();
        while (true) {
            NestingNode child = parseNesting(expression, index);
            if (child == null) {
                return null;
            }
            children.add(child);
            if (index[0] >= expression.length()) {
                return null;
            }
            char next = expression.charAt(index[0]);
            if (next == ',') {
                index[0]++;
                continue;
            }
            if (next == ')') {
                index[0]++;
                return new NestingNode(token, children);
            }
            return null;
        }
    }

    /**
     * FR-REL-01/08/09：按外层关系校验操作数个数和内层关系类型。
     * S/M 两个操作数；J/I 两个及以上；A 第一个必须是命题、第二个是命题或 S；
     * S 可嵌 J/M，M 可嵌 J，J 可嵌 M，I 不参与嵌套。
     */
    private boolean validNesting(NestingNode node) {
        if (node.children().isEmpty()) {
            return true;
        }
        String type = node.type().toUpperCase();
        List<NestingNode> children = node.children();
        int size = children.size();
        return switch (type) {
            case "S" -> size == 2 && children.stream()
                    .allMatch(child -> child.children().isEmpty() || isNestedType(child, "J", "M"));
            case "M" -> size == 2 && children.stream()
                    .allMatch(child -> child.children().isEmpty() || isNestedType(child, "J"));
            case "J" -> size >= 2 && children.stream()
                    .allMatch(child -> child.children().isEmpty() || isNestedType(child, "M"));
            case "I" -> size >= 2 && children.stream().allMatch(child -> child.children().isEmpty());
            case "A" -> size == 2
                    && children.get(0).children().isEmpty()
                    && (children.get(1).children().isEmpty() || isNestedType(children.get(1), "S"));
            default -> false;
        };
    }

    private boolean isNestedType(NestingNode node, String... allowed) {
        if (!validNesting(node)) {
            return false;
        }
        String type = node.type().toUpperCase();
        for (String candidate : allowed) {
            if (candidate.equals(type)) {
                return true;
            }
        }
        return false;
    }

    private record NestingNode(String type, List<NestingNode> children) {
    }

    @Override
    public List<String> findIsolated(List<Relation> relations, List<String> propositionIds) {
        List<String> result = new ArrayList<>();
        if (propositionIds == null) {
            return result;
        }
        Set<String> used = new LinkedHashSet<>();
        if (relations != null) {
            for (Relation relation : relations) {
                if (relation != null && relation.elementIds() != null) {
                    used.addAll(relation.elementIds());
                }
            }
        }
        Set<String> added = new LinkedHashSet<>();
        for (String id : propositionIds) {
            if (id != null && !used.contains(id) && added.add(id)) {
                result.add(id);
            }
        }
        return result;
    }

    @Override
    public Agreement compareRelations(List<Relation> a, List<Relation> b) {
        List<Relation> left = a == null ? List.of() : a;
        List<Relation> right = b == null ? List.of() : b;
        Map<String, Integer> fullA = new HashMap<>();
        Map<String, Integer> fullB = new HashMap<>();
        Map<String, Set<String>> directionsA = new HashMap<>();
        Map<String, Set<String>> directionsB = new HashMap<>();
        Map<String, String> displayA = new HashMap<>();
        Map<String, String> displayB = new HashMap<>();
        for (Relation relation : left) {
            collect(relation, fullA, directionsA, displayA);
        }
        for (Relation relation : right) {
            collect(relation, fullB, directionsB, displayB);
        }
        int total = fullA.values().stream().mapToInt(Integer::intValue).sum()
                + fullB.values().stream().mapToInt(Integer::intValue).sum();
        int matched = 0;
        Set<String> fullKeys = new LinkedHashSet<>();
        fullKeys.addAll(fullA.keySet());
        fullKeys.addAll(fullB.keySet());
        for (String key : fullKeys) {
            matched += Math.min(fullA.getOrDefault(key, 0), fullB.getOrDefault(key, 0));
        }
        double agreement = total == 0 ? 0.0 : (2.0 * matched) / total;
        double difference = 1.0 - agreement;
        List<DiffItem> items = new ArrayList<>();
        if (total == 0) {
            items.add(new DiffItem("无数据", "关系", "", "", "两人都没有关系结果"));
            return new Agreement(agreement, difference, items);
        }
        Set<String> baseKeys = new LinkedHashSet<>();
        baseKeys.addAll(directionsA.keySet());
        baseKeys.addAll(directionsB.keySet());
        for (String base : baseKeys) {
            Set<String> leftDirections = directionsA.get(base);
            Set<String> rightDirections = directionsB.get(base);
            String display = displayA.containsKey(base) ? displayA.get(base) : displayB.getOrDefault(base, base);
            if (leftDirections != null && rightDirections != null) {
                if (!leftDirections.equals(rightDirections)) {
                    items.add(new DiffItem("关系方向", display,
                            String.join(",", leftDirections), String.join(",", rightDirections), "关系方向不一致"));
                }
            } else if (leftDirections != null) {
                items.add(new DiffItem("标注边界", display,
                        String.join(",", leftDirections), "", "仅甲标注"));
            } else {
                items.add(new DiffItem("标注边界", display,
                        "", String.join(",", rightDirections), "仅乙标注"));
            }
        }
        return new Agreement(agreement, difference, items);
    }

    private void collect(Relation relation, Map<String, Integer> full, Map<String, Set<String>> directions,
                         Map<String, String> display) {
        if (relation == null) {
            return;
        }
        String base = baseKey(relation);
        String direction = relation.direction() == null ? "" : relation.direction().trim();
        String key = base + "|" + direction;
        full.merge(key, 1, Integer::sum);
        directions.computeIfAbsent(base, ignored -> new LinkedHashSet<>()).add(direction);
        String text = relation.formalExpression() == null || relation.formalExpression().isBlank()
                ? base : relation.formalExpression();
        display.putIfAbsent(base, text);
    }

    private String baseKey(Relation relation) {
        String type = relation.type() == null ? "" : relation.type().trim();
        List<String> ids = new ArrayList<>();
        if (relation.elementIds() != null) {
            for (String id : relation.elementIds()) {
                if (id != null) {
                    ids.add(id);
                }
            }
        }
        if (ids.isEmpty()) {
            String fallback = relation.formalExpression() == null ? relation.relationId() : relation.formalExpression();
            return type + "|" + (fallback == null ? "" : fallback);
        }
        Collections.sort(ids);
        return type + "|" + String.join(",", ids);
    }

    private boolean opposes(String left, String right) {
        if (containsAny(left, OPPOSITION_WORDS) || containsAny(right, OPPOSITION_WORDS)) {
            return true;
        }
        return left.equals("不" + right) || right.equals("不" + left)
                || left.equals("并非" + right) || right.equals("并非" + left);
    }

    private boolean shareTerm(String left, String right) {
        if (left.length() < 2 || right.length() < 2) {
            return false;
        }
        for (int i = 0; i < left.length() - 1; i++) {
            String term = left.substring(i, i + 2);
            if (!STOP_TERMS.contains(term) && right.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private boolean isGeneralType(String type) {
        String value = type == null ? "" : type.trim();
        return "GF".equals(value) || "GM".equals(value) || value.startsWith("GM-");
    }

    private boolean isIndividualType(String type) {
        String value = type == null ? "" : type.trim();
        return "SF".equals(value) || "SM".equals(value) || "SM-C".equals(value);
    }

    private boolean sameBaseType(String left, String right) {
        String baseLeft = baseType(left);
        String baseRight = baseType(right);
        return !baseLeft.isEmpty() && baseLeft.equals(baseRight);
    }

    private String baseType(String type) {
        String value = type == null ? "" : type.trim();
        if ("SF".equals(value) || "GF".equals(value)) {
            return value;
        }
        if ("SM".equals(value) || "SM-C".equals(value)) {
            return "SM";
        }
        if ("GM".equals(value) || value.startsWith("GM-")) {
            return "GM";
        }
        return "";
    }

    private boolean containsAny(String text, String... words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private String propositionId(Proposition proposition, String fallback) {
        if (proposition != null && proposition.propositionId() != null
                && !proposition.propositionId().isBlank()) {
            return proposition.propositionId();
        }
        return fallback;
    }

    private int suffixNumber(String value) {
        if (value == null) {
            return -1;
        }
        int end = value.length();
        int start = end;
        while (start > 0 && Character.isDigit(value.charAt(start - 1))) {
            start--;
        }
        if (start == end) {
            return -1;
        }
        try {
            return Integer.parseInt(value.substring(start, end));
        } catch (NumberFormatException exception) {
            return -1;
        }
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("[\\s，。；、：,.;:!?！？\"“”‘’()（）\\[\\]【】]", "");
    }
}
