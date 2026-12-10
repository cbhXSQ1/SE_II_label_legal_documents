package com.seii.legal.rule.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.DiagramReview;
import com.seii.legal.data.entity.DiffItem;
import com.seii.legal.rule.adjudication.AdjudicationRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class DefaultAdjudicationRule implements AdjudicationRule {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Pattern RELATION_PATTERN = Pattern.compile("[SJMAI]\\s*\\(");
    private static final Pattern LABEL_PATTERN = Pattern.compile(
            "(^|[^A-Z])(GM(-[A-Z]+)?|SM(-[A-Z]+)?|SF|GF|JG|JD|IS|AS|SS|NON-O)([^A-Z]|$)");
    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("[PR]\\d+");
    private static final String TYPE_LABEL = "标签选择";
    private static final String TYPE_BOUNDARY = "标注边界";
    private static final String TYPE_DIRECTION = "关系方向";
    private static final String TYPE_DIAGRAM = "图示结构";

    public DefaultAdjudicationRule() {
    }

    @Override
    public Agreement difference(String a, String b, RoundType round) {
        List<String> left = parse(a);
        List<String> right = parse(b);
        if (left.isEmpty() && right.isEmpty()) {
            return new Agreement(0.0, 0.0, List.of());
        }
        int same = intersection(left, right).size();
        double ratio = (2.0 * same) / (left.size() + right.size());
        double agreement = ratio * 100.0;
        double difference = (1.0 - ratio) * 100.0;
        return new Agreement(agreement, difference, classifyTokens(left, right, round));
    }

    @Override
    public List<DiffItem> classify(String a, String b, RoundType round) {
        return classifyTokens(parse(a), parse(b), round);
    }

    @Override
    public boolean aboveEighty(Agreement agreement) {
        if (agreement == null) {
            return false;
        }
        double value = agreement.agreement();
        double ratio = value > 1.0 ? value / 100.0 : value;
        return ratio >= 0.8;
    }

    @Override
    public List<String> fourPrinciples(List<DiffItem> cutConflicts) {
        if (cutConflicts == null || cutConflicts.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> unified = new LinkedHashSet<>();
        for (DiffItem item : cutConflicts) {
            if (item == null) {
                continue;
            }
            String chosen = blank(item.valueA()) ? item.valueB() : item.valueA();
            if (!blank(chosen)) {
                unified.add(chosen.trim());
            }
        }
        return new ArrayList<>(unified);
    }

    @Override
    public List<String> checkFinalVersion(
            List<AdjudicationRecord> decisions,
            List<DiagramReview> reviews,
            CutVersion unifiedCut) {
        List<String> issues = new ArrayList<>();
        if (decisions == null || decisions.isEmpty()) {
            issues.add("冲突尚未裁定");
        } else {
            boolean undecided = decisions.stream()
                    .anyMatch(item -> item == null || blank(item.result()) || expertSuspended(item));
            if (undecided) {
                issues.add("存在未裁定的冲突");
            }
        }
        if (reviews == null || reviews.isEmpty()) {
            issues.add("图示尚未审查");
        } else if (!passed(latest(reviews))) {
            // 退回后重新审查时只认最新一条，历史“通过”不能继续算数。
            issues.add("图示审查未通过");
        }
        if (unifiedCut == null) {
            issues.add("统一切分版本尚未确认");
        } else if (unifiedCut.cutPoints() == null || unifiedCut.cutPoints().isEmpty()) {
            issues.add("统一切分版本为空");
        }
        return issues;
    }

    @Override
    public boolean singleAnnotator(int submissionCount) {
        return submissionCount < 2;
    }

    private List<DiffItem> classifyTokens(List<String> left, List<String> right, RoundType round) {
        if (left.isEmpty() && right.isEmpty()) {
            return List.of();
        }
        Set<String> same = intersection(left, right);
        List<String> leftOnly = without(left, same);
        List<String> rightOnly = without(right, same);
        List<DiffItem> items = new ArrayList<>();
        int count = Math.max(leftOnly.size(), rightOnly.size());
        for (int index = 0; index < count; index++) {
            String valueA = index < leftOnly.size() ? leftOnly.get(index) : null;
            String valueB = index < rightOnly.size() ? rightOnly.get(index) : null;
            String type = typeOf(valueA, valueB, round);
            items.add(new DiffItem(type, objectOf(valueA, valueB, index), valueA, valueB, noteOf(type)));
        }
        return items;
    }

    private String typeOf(String valueA, String valueB, RoundType round) {
        if (round == RoundType.CUTTING) {
            return TYPE_BOUNDARY;
        }
        String token = blank(valueA) ? valueB : valueA;
        String normalized = token == null ? "" : token.trim().toUpperCase(Locale.ROOT);
        if (containsAny(normalized, "图示", "DIAGRAM", "GRAPH", "节点", "NODE", "EDGE", "→", "->")) {
            return TYPE_DIAGRAM;
        }
        if (RELATION_PATTERN.matcher(normalized).find() || containsAny(normalized, "关系", "RELATION")) {
            return TYPE_DIRECTION;
        }
        if (LABEL_PATTERN.matcher(normalized).find() || containsAny(normalized, "标签", "LABEL", "类型")) {
            return TYPE_LABEL;
        }
        return TYPE_BOUNDARY;
    }

    private String objectOf(String valueA, String valueB, int index) {
        String token = blank(valueA) ? valueB : valueA;
        if (blank(token)) {
            return "差异项" + (index + 1);
        }
        Matcher matcher = IDENTIFIER_PATTERN.matcher(token);
        if (matcher.find()) {
            return matcher.group().toUpperCase(Locale.ROOT);
        }
        int separator = separatorIndex(token);
        if (separator > 0) {
            return token.substring(0, separator).trim();
        }
        String trimmed = token.trim();
        return trimmed.length() > 24 ? trimmed.substring(0, 24) : trimmed;
    }

    private String noteOf(String type) {
        return switch (type) {
            case TYPE_LABEL -> "标签选择不一致";
            case TYPE_DIRECTION -> "关系方向不一致";
            case TYPE_DIAGRAM -> "图示结构不一致";
            default -> "标注边界不一致";
        };
    }

    private boolean expertSuspended(AdjudicationRecord record) {
        if (record == null || blank(record.result())) {
            return false;
        }
        String method = record.method() == null ? "" : record.method();
        return method.contains("专家") || record.result().contains("专家");
    }

    private DiagramReview latest(List<DiagramReview> reviews) {
        if (reviews == null) {
            return null;
        }
        return reviews.stream()
                .filter(java.util.Objects::nonNull)
                .max(Comparator
                        .comparing((DiagramReview review) -> review.reviewedAt() == null
                                ? LocalDateTime.MIN : review.reviewedAt())
                        .thenComparing(review -> review.reviewId() == null ? "" : review.reviewId()))
                .orElse(null);
    }

    private boolean passed(DiagramReview review) {
        if (review == null || blank(review.result())) {
            return false;
        }
        if (review.errors() != null && !review.errors().isEmpty()) {
            return false;
        }
        String result = review.result().trim().toUpperCase(Locale.ROOT);
        if (result.contains("不通过") || result.contains("未通过")) {
            return false;
        }
        return result.contains("通过")
                || result.equals("PASS")
                || result.equals("PASSED")
                || result.equals("APPROVED");
    }

    private List<String> parse(String content) {
        if (blank(content)) {
            return List.of();
        }
        String trimmed = content.trim();
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            try {
                JsonNode node = OBJECT_MAPPER.readTree(trimmed);
                List<String> tokens = new ArrayList<>();
                collect(node, tokens);
                return normalize(tokens);
            } catch (Exception ignored) {
                return normalize(split(trimmed));
            }
        }
        return normalize(split(trimmed));
    }

    private void collect(JsonNode node, List<String> tokens) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                collect(child, tokens);
            }
            return;
        }
        if (node.isObject()) {
            boolean structured = false;
            var fields = node.fields();
            while (fields.hasNext()) {
                JsonNode child = fields.next().getValue();
                if (child != null && (child.isArray() || child.isObject())) {
                    structured = true;
                    break;
                }
            }
            if (structured) {
                fields = node.fields();
                while (fields.hasNext()) {
                    collect(fields.next().getValue(), tokens);
                }
            } else {
                tokens.add(canonical(node));
            }
            return;
        }
        tokens.add(node.asText());
    }

    private String canonical(JsonNode node) {
        if (node.isObject()) {
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            Collections.sort(names);
            StringBuilder builder = new StringBuilder("{");
            for (String name : names) {
                if (builder.length() > 1) {
                    builder.append(',');
                }
                builder.append(name).append('=').append(canonical(node.get(name)));
            }
            return builder.append('}').toString();
        }
        if (node.isArray()) {
            StringBuilder builder = new StringBuilder("[");
            for (JsonNode child : node) {
                if (builder.length() > 1) {
                    builder.append(',');
                }
                builder.append(canonical(child));
            }
            return builder.append(']').toString();
        }
        return node.asText();
    }

    private List<String> normalize(List<String> tokens) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String token : tokens) {
            if (blank(token)) {
                continue;
            }
            String value = token.trim();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            value = value.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return new ArrayList<>(result);
    }

    private List<String> split(String text) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        char quote = 0;
        for (int index = 0; index < text.length(); index++) {
            char value = text.charAt(index);
            if (quote != 0) {
                current.append(value);
                if (value == quote) {
                    quote = 0;
                }
                continue;
            }
            if (value == '"' || value == '\'') {
                quote = value;
                current.append(value);
                continue;
            }
            if (value == '(' || value == '[' || value == '{') {
                depth++;
                current.append(value);
                continue;
            }
            if (value == ')' || value == ']' || value == '}') {
                depth = Math.max(0, depth - 1);
                current.append(value);
                continue;
            }
            if (depth == 0 && isSeparator(value)) {
                addToken(tokens, current);
                continue;
            }
            current.append(value);
        }
        addToken(tokens, current);
        return tokens;
    }

    private void addToken(List<String> tokens, StringBuilder current) {
        String value = current.toString().trim();
        if (!value.isEmpty()) {
            tokens.add(value);
        }
        current.setLength(0);
    }

    private boolean isSeparator(char value) {
        return value == ',' || value == '，' || value == ';' || value == '；'
                || value == '、' || value == '\n' || value == '\r';
    }

    private Set<String> intersection(List<String> left, List<String> right) {
        Set<String> result = new LinkedHashSet<>(left);
        result.retainAll(new LinkedHashSet<>(right));
        return result;
    }

    private List<String> without(List<String> values, Set<String> same) {
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (!same.contains(value)) {
                result.add(value);
            }
        }
        return result;
    }

    private int separatorIndex(String token) {
        int equals = token.indexOf('=');
        int colon = token.indexOf(':');
        if (equals < 0) {
            return colon;
        }
        if (colon < 0) {
            return equals;
        }
        return Math.min(equals, colon);
    }

    private boolean containsAny(String value, String... parts) {
        for (String part : parts) {
            if (value.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
