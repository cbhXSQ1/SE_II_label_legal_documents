package com.seii.legal.data.mysql;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.data.entity.GuideCatalog;
import com.seii.legal.data.entity.GuideDiagramRules;
import com.seii.legal.data.entity.GuideEdgeRule;
import com.seii.legal.data.entity.GuideNodeRule;
import com.seii.legal.data.entity.GuideRelationItem;
import com.seii.legal.data.entity.GuideTypeItem;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.dao.DataRetrievalFailureException;

/**
 * 指南结构化内容的 JSON 编解码，兼容旧版字符串数组和纯文本图示规则。
 */
final class GuideJson {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private static final Pattern CODE_AND_NAME = Pattern.compile(
            "^\\s*([A-Za-z][A-Za-z0-9-]{0,11})\\s*(?:[（(：:\\s]+\\s*(.+?)\\s*[)）]?)?\\s*$");

    private GuideJson() {
    }

    static String encode(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalArgumentException("无法序列化指南内容", exception);
        }
    }

    static List<GuideTypeItem> decodeTypes(String json) {
        JsonNode root = parse(json);
        if (root == null || !root.isArray()) {
            return List.of();
        }
        List<GuideTypeItem> items = new ArrayList<>();
        for (JsonNode node : root) {
            if (node == null || node.isNull()) {
                continue;
            }
            if (node.isTextual()) {
                GuideTypeItem item = fromLegacyType(node.asText());
                if (item != null) {
                    items.add(item);
                }
                continue;
            }
            String code = text(node, "code");
            if (code == null || code.isBlank()) {
                continue;
            }
            String name = text(node, "name");
            String group = text(node, "group");
            String description = text(node, "description");
            GuideTypeItem known = GuideCatalog.type(code);
            if ((name == null || name.isBlank()) && known != null) {
                name = known.name();
            }
            if ((group == null || group.isBlank()) && known != null) {
                group = known.group();
            }
            items.add(new GuideTypeItem(code.trim(), name, group, description));
        }
        return List.copyOf(items);
    }

    static List<GuideRelationItem> decodeRelations(String json) {
        JsonNode root = parse(json);
        if (root == null || !root.isArray()) {
            return List.of();
        }
        List<GuideRelationItem> items = new ArrayList<>();
        for (JsonNode node : root) {
            if (node == null || node.isNull()) {
                continue;
            }
            if (node.isTextual()) {
                GuideRelationItem item = fromLegacyRelation(node.asText());
                if (item != null) {
                    items.add(item);
                }
                continue;
            }
            String code = text(node, "code");
            if (code == null || code.isBlank()) {
                continue;
            }
            GuideRelationItem known = GuideCatalog.relation(code);
            String name = firstNonBlank(text(node, "name"), known == null ? null : known.name(), code);
            String lineStyle = firstNonBlank(text(node, "lineStyle"), known == null ? null : known.lineStyle(), "solid");
            boolean arrow = node.has("arrow") ? node.path("arrow").asBoolean(true)
                    : known == null || known.arrow();
            String color = firstNonBlank(text(node, "color"), known == null ? null : known.color(), "#909399");
            String formal = firstNonBlank(text(node, "formal"), known == null ? null : known.formal());
            String description = firstNonBlank(text(node, "description"),
                    known == null ? null : known.description());
            items.add(new GuideRelationItem(code.trim(), name, lineStyle, arrow, color, formal, description));
        }
        return List.copyOf(items);
    }

    static GuideDiagramRules decodeRules(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("{")) {
            try {
                GuideDiagramRules rules = MAPPER.readValue(trimmed, GuideDiagramRules.class);
                if (rules == null) {
                    return GuideCatalog.diagramRules();
                }
                Map<String, GuideNodeRule> nodes = rules.nodes() == null
                        ? new LinkedHashMap<>() : new LinkedHashMap<>(rules.nodes());
                Map<String, GuideEdgeRule> edges = rules.edges() == null
                        ? new LinkedHashMap<>() : new LinkedHashMap<>(rules.edges());
                List<String> legend = rules.legend() == null ? List.of() : List.copyOf(rules.legend());
                return new GuideDiagramRules(Map.copyOf(nodes), Map.copyOf(edges), legend);
            } catch (Exception exception) {
                throw new DataRetrievalFailureException("无法读取图示规则", exception);
            }
        }
        // 旧版把图示规则当作换行文本保存，尽量保留原文作为图例。
        List<String> legend = trimmed.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .toList();
        GuideDiagramRules defaults = GuideCatalog.diagramRules();
        return new GuideDiagramRules(defaults.nodes(), defaults.edges(),
                legend.isEmpty() ? defaults.legend() : legend);
    }

    private static GuideTypeItem fromLegacyType(String value) {
        String token = value == null ? "" : value.trim();
        if (token.isEmpty()) {
            return null;
        }
        Matcher reverse = Pattern.compile("^(.+?)\\s*[（(]\\s*([A-Za-z][A-Za-z0-9-]{0,11})\\s*[)）]\\s*$")
                .matcher(token);
        if (reverse.matches()) {
            String name = reverse.group(1).trim();
            String code = reverse.group(2);
            GuideTypeItem known = GuideCatalog.type(code);
            if (known != null) {
                return new GuideTypeItem(code, name, known.group(), known.description());
            }
            return new GuideTypeItem(code, name, null, null);
        }
        Matcher matcher = CODE_AND_NAME.matcher(token);
        if (matcher.matches()) {
            String code = matcher.group(1);
            String name = matcher.group(2);
            GuideTypeItem known = GuideCatalog.type(code);
            if (known != null) {
                return new GuideTypeItem(code, firstNonBlank(name, known.name()), known.group(),
                        known.description());
            }
            if (name == null || name.isBlank()) {
                return null;
            }
            return new GuideTypeItem(code, name.trim(), null, null);
        }
        return null;
    }

    private static GuideRelationItem fromLegacyRelation(String value) {
        String token = value == null ? "" : value.trim();
        if (token.isEmpty()) {
            return null;
        }
        Matcher matcher = CODE_AND_NAME.matcher(token);
        if (!matcher.matches()) {
            return null;
        }
        String code = matcher.group(1);
        GuideRelationItem known = GuideCatalog.relation(code);
        if (known == null) {
            return new GuideRelationItem(code, firstNonBlank(matcher.group(2), code));
        }
        return new GuideRelationItem(code, firstNonBlank(matcher.group(2), known.name()),
                known.lineStyle(), known.arrow(), known.color(), known.formal(), known.description());
    }

    private static JsonNode parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readTree(json);
        } catch (Exception exception) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
