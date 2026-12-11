package com.seii.legal.rule.impl;

import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.zip.SafeZipReader;
import com.seii.legal.data.entity.GuideCatalog;
import com.seii.legal.data.entity.GuideDiagramRules;
import com.seii.legal.data.entity.GuideEdgeRule;
import com.seii.legal.data.entity.GuideNodeRule;
import com.seii.legal.data.entity.GuideRelationItem;
import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.rule.guide.GuideRule;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

@Component
public class DefaultGuideRule implements GuideRule {

    static final String PARSE_ERROR = "指南文件格式不正确或无法解析";

    private static final Set<String> NON_PROPOSITION_CODES = Set.of(
            "IS", "AS", "SS", "JG", "JD", "Non-O");
    private static final Set<String> PROPOSITION_CODES = Set.of(
            "SF", "GF", "SM", "GM", "SM-C", "GM-L", "GM-I", "GM-U", "GM-M", "GM-O");
    private static final Set<String> RELATION_CODES = Set.of("S", "J", "M", "A", "I");
    private static final Map<String, String> RELATION_NAME_CODES = Map.of(
            "支持关系", "S", "反对关系", "A", "组合关系", "J", "匹配关系", "M", "同一关系", "I");

    private static final Pattern SIMPLE_CODE = Pattern.compile("^(Non-O|[A-Z]{1,3}(?:-[A-Z])?)$");
    private static final Pattern NAME_AND_CODE = Pattern.compile(
            "^(.+?)\\s*[（(]\\s*([A-Za-z][A-Za-z0-9-]{0,11})\\s*[)）]\\s*$");
    private static final Pattern RELATION_NAME_CODE = Pattern.compile(
            "[（(][^（）()]*?[,，\\s]([SJMAI])[)）]\\s*$");
    private static final Pattern CODE_AND_NAME = Pattern.compile(
            "^([A-Za-z][A-Za-z0-9-]{0,11})\\s*(?:[（(：:\\-]\\s*(.+?)\\s*[)）]?)?\\s*$");

    private static final List<String> NON_PROPOSITION_PREFIXES = List.of(
            "非命题要素", "非命题类型", "非命题", "nonProposition", "non-proposition", "nonprop");
    private static final List<String> PROPOSITION_PREFIXES = List.of(
            "命题要素", "命题类型", "命题", "proposition", "prop");
    private static final List<String> RELATION_PREFIXES = List.of(
            "关系类型", "关系", "relations", "relation");
    private static final List<String> DIAGRAM_PREFIXES = List.of(
            "图示规则", "图示", "diagramRules", "diagram");

    private static final List<String> NON_PROPOSITION_ORDER = List.of(
            "IS", "AS", "SS", "JG", "JD", "Non-O");
    private static final List<String> PROPOSITION_ORDER = List.of(
            "SF", "GF", "SM", "SM-C", "GM", "GM-L", "GM-I", "GM-U", "GM-M", "GM-O");
    private static final List<String> RELATION_ORDER = List.of("S", "A", "J", "M", "I");

    public DefaultGuideRule() {
    }

    @Override
    public boolean canSaveVersion(String version, List<GuideVersion> existing) {
        if (version == null || version.isBlank()) {
            return false;
        }
        if (existing == null || existing.isEmpty()) {
            return true;
        }
        String candidate = version.trim();
        for (GuideVersion item : existing) {
            if (item != null && item.version() != null
                    && candidate.equalsIgnoreCase(item.version().trim())) {
                return false;
            }
        }
        return true;
    }

    @Override
    public GuideContent readLabels(byte[] guideFile, String format) {
        return parseLabels(guideFile, format).content();
    }

    @Override
    public GuideParseResult parseLabels(byte[] guideFile, String format) {
        boolean docx = isDocx(format, guideFile);
        ExtractedContent extracted;
        if (guideFile == null || guideFile.length == 0) {
            extracted = new ExtractedContent(List.of(), List.of());
        } else if (docx) {
            extracted = extractDocx(guideFile);
        } else {
            String text = new String(guideFile, StandardCharsets.UTF_8);
            extracted = new ExtractedContent(List.of(), text.lines().toList());
        }

        Parsed parsed = parseTableRows(extracted.rows());
        if (parsed.isEmpty()) {
            parsed = parsePrefixedLines(extracted.paragraphs());
        }
        return parsed.toResult();
    }

    private static boolean isDocx(String format, byte[] content) {
        if (format != null) {
            String normalized = format.trim().toLowerCase(Locale.ROOT);
            if (normalized.endsWith("docx") || normalized.contains("wordprocessingml")) {
                return true;
            }
        }
        return content != null && content.length >= 2
                && content[0] == 'P' && content[1] == 'K';
    }

    private static ExtractedContent extractDocx(byte[] content) {
        String xml = documentXml(content);
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setExpandEntityReferences(false);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            Document document = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

            List<List<String>> rows = new ArrayList<>();
            NodeList tables = document.getElementsByTagName("w:tbl");
            for (int i = 0; i < tables.getLength(); i++) {
                Element table = (Element) tables.item(i);
                NodeList tableRows = table.getElementsByTagName("w:tr");
                if (isExampleTable(tableRows)) {
                    continue;
                }
                for (int j = 0; j < tableRows.getLength(); j++) {
                    Element row = (Element) tableRows.item(j);
                    NodeList cells = row.getElementsByTagName("w:tc");
                    List<String> values = new ArrayList<>();
                    for (int k = 0; k < cells.getLength(); k++) {
                        values.add(textOf((Element) cells.item(k)).trim());
                    }
                    if (values.stream().anyMatch(value -> !value.isBlank())) {
                        rows.add(List.copyOf(values));
                    }
                }
            }

            List<String> paragraphs = new ArrayList<>();
            NodeList allParagraphs = document.getElementsByTagName("w:p");
            for (int i = 0; i < allParagraphs.getLength(); i++) {
                String text = textOf((Element) allParagraphs.item(i)).trim();
                if (!text.isEmpty()) {
                    paragraphs.add(text);
                }
            }
            return new ExtractedContent(List.copyOf(rows), List.copyOf(paragraphs));
        } catch (Exception exception) {
            throw new BusinessException(PARSE_ERROR);
        }
    }

    /**
     * “类别 | 示例”表只列示例句，不含标签定义；按“代码 | 名称”解析会把示例句当成名称，
     * 与正式编码表冲突并误报“标签代码重复”。这类表整体跳过。
     */
    private static boolean isExampleTable(NodeList tableRows) {
        if (tableRows == null || tableRows.getLength() == 0) {
            return false;
        }
        NodeList cells = ((Element) tableRows.item(0)).getElementsByTagName("w:tc");
        List<String> header = new ArrayList<>();
        for (int k = 0; k < cells.getLength(); k++) {
            header.add(textOf((Element) cells.item(k)).trim());
        }
        return header.contains("示例") && !header.contains("名称")
                && !header.contains("代码") && !header.contains("标签");
    }

    private static String documentXml(byte[] content) {
        try {
            byte[] xml = SafeZipReader.readEntry(content, "word/document.xml");
            if (xml != null) {
                return new String(xml, StandardCharsets.UTF_8);
            }
        } catch (SafeZipReader.LimitExceededException exception) {
            throw new BusinessException(SafeZipReader.LIMIT_MESSAGE);
        } catch (IOException | IllegalArgumentException exception) {
            throw new BusinessException(PARSE_ERROR);
        }
        throw new BusinessException(PARSE_ERROR);
    }

    private static String textOf(Element element) {
        StringBuilder builder = new StringBuilder();
        NodeList texts = element.getElementsByTagName("w:t");
        for (int i = 0; i < texts.getLength(); i++) {
            Node node = texts.item(i);
            builder.append(node.getTextContent());
        }
        return builder.toString();
    }

    private static Parsed parseTableRows(List<List<String>> rows) {
        Parsed parsed = new Parsed();
        if (rows == null || rows.isEmpty()) {
            return parsed;
        }
        for (List<String> row : rows) {
            if (row == null || row.isEmpty()) {
                continue;
            }
            List<String> cells = row.stream().map(value -> value == null ? "" : value.trim()).toList();
            String first = cells.get(0);

            // 基础类型网格：事实 | 个别事实判断（SF） | 一般事实判断（GF）
            for (int i = 1; i < cells.size(); i++) {
                Matcher nameCode = NAME_AND_CODE.matcher(cells.get(i));
                if (!nameCode.matches()) {
                    continue;
                }
                String code = nameCode.group(2).trim();
                if (!PROPOSITION_CODES.contains(code) && !NON_PROPOSITION_CODES.contains(code)) {
                    continue;
                }
                String name = nameCode.group(1).trim();
                String group = groupFromHeading(first, code);
                if (PROPOSITION_CODES.contains(code)) {
                    parsed.addProposition(new GuideTypeItem(code, name, group, null));
                } else {
                    parsed.addNonProposition(new GuideTypeItem(code, name, group, null));
                }
                parsed.found = true;
            }

            // 图示规则：支持关系 | 使用带实心圆节点的有向边表示……
            String methodText = cells.size() > 1 ? String.join(" ", cells.subList(1, cells.size())) : "";
            if (looksLikeDiagramRule(methodText)) {
                String code = relationCodeByName(first, parsed.relations);
                if (code != null) {
                    parsed.edgeRules.put(code, edgeRule(code, methodText, parsed.relations.get(code)));
                    parsed.legend.add(first + "：" + methodText);
                    parsed.found = true;
                }
                continue;
            }

            // 关系定义：支持关系（Support，S） | 结构说明 | 形式化表达
            String relationCode = relationCode(first);
            if (relationCode != null && cells.size() >= 2) {
                String name = first.replaceAll("[（(].*$", "").trim();
                if (!name.isEmpty()) {
                    GuideRelationItem known = GuideCatalog.relation(relationCode);
                    String formal = cells.size() > 2 ? blankToNull(cells.get(2)) : null;
                    parsed.addRelationItem(new GuideRelationItem(
                            relationCode,
                            name,
                            known == null ? "solid" : known.lineStyle(),
                            known == null || known.arrow(),
                            known == null ? "#909399" : known.color(),
                            formal,
                            blankToNull(cells.get(1))));
                    parsed.found = true;
                }
                continue;
            }

            // 编码表：IS | 争议焦点 | 定义说明……
            String code = first.trim();
            if (NON_PROPOSITION_CODES.contains(code) || PROPOSITION_CODES.contains(code)) {
                String name = cells.size() > 1 ? cells.get(1).trim() : "";
                if (isNameLike(name)) {
                    String description = cells.size() > 2 && isDescription(cells.get(2))
                            ? cells.get(2).trim() : null;
                    if (NON_PROPOSITION_CODES.contains(code)) {
                        parsed.addNonProposition(new GuideTypeItem(code, name, null, description));
                    } else {
                        parsed.addProposition(new GuideTypeItem(code, name, groupOf(code), description));
                    }
                    parsed.found = true;
                }
            }
        }
        return parsed;
    }

    private static Parsed parsePrefixedLines(List<String> lines) {
        Parsed parsed = new Parsed();
        if (lines == null || lines.isEmpty()) {
            return parsed;
        }
        for (String rawLine : lines) {
            String line = rawLine == null ? "" : rawLine.replace("\uFEFF", "").trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                continue;
            }
            boolean matched = collectPrefixed(line, NON_PROPOSITION_PREFIXES,
                    values -> values.forEach(value -> addType(parsed, value, false)));
            matched |= collectPrefixed(line, PROPOSITION_PREFIXES,
                    values -> values.forEach(value -> addType(parsed, value, true)));
            matched |= collectPrefixed(line, RELATION_PREFIXES,
                    values -> values.forEach(value -> addRelation(parsed, value)));
            matched |= collectPrefixed(line, DIAGRAM_PREFIXES,
                    values -> {
                        if (!values.isEmpty()) {
                            parsed.legend.add(String.join("，", values));
                            parsed.found = true;
                        }
                    });
            if (matched) {
                parsed.found = true;
            }
        }
        return parsed;
    }

    private static boolean collectPrefixed(String line, List<String> prefixes,
            java.util.function.Consumer<List<String>> consumer) {
        for (String prefix : prefixes) {
            if (!line.regionMatches(true, 0, prefix, 0, prefix.length())) {
                continue;
            }
            String payload = line.substring(prefix.length()).trim();
            while (!payload.isEmpty()
                    && (payload.charAt(0) == ':' || payload.charAt(0) == '：'
                    || payload.charAt(0) == '=' || payload.charAt(0) == '-'
                    || payload.charAt(0) == '、')) {
                payload = payload.substring(1).trim();
            }
            if (payload.isEmpty()) {
                return true;
            }
            List<String> values = new ArrayList<>();
            for (String value : payload.split("[,，、;；\\s]+")) {
                if (!value.isBlank()) {
                    values.add(value.trim());
                }
            }
            consumer.accept(values);
            return true;
        }
        return false;
    }

    private static void addType(Parsed parsed, String token, boolean proposition) {
        GuideTypeItem item = parseTypeToken(token);
        if (item == null) {
            return;
        }
        if (proposition) {
            parsed.addProposition(item);
        } else {
            parsed.addNonProposition(item);
        }
    }

    private static void addRelation(Parsed parsed, String token) {
        GuideTypeItem item = parseTypeToken(token);
        if (item == null || !RELATION_CODES.contains(item.code())) {
            return;
        }
        GuideRelationItem known = GuideCatalog.relation(item.code());
        parsed.addRelationItem(new GuideRelationItem(
                item.code(),
                item.name() == null ? item.code() : item.name(),
                known == null ? "solid" : known.lineStyle(),
                known == null || known.arrow(),
                known == null ? "#909399" : known.color(),
                known == null ? null : known.formal(),
                known == null ? null : known.description()));
    }

    private static GuideTypeItem parseTypeToken(String token) {
        String value = token == null ? "" : token.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (SIMPLE_CODE.matcher(value).matches()) {
            GuideTypeItem known = GuideCatalog.type(value);
            if (known != null) {
                return known;
            }
            if (RELATION_CODES.contains(value)) {
                GuideRelationItem relation = GuideCatalog.relation(value);
                return new GuideTypeItem(value, relation == null ? value : relation.name(),
                        null, null);
            }
            return null;
        }
        Matcher nameCode = NAME_AND_CODE.matcher(value);
        if (nameCode.matches()) {
            String code = nameCode.group(2).trim();
            String name = nameCode.group(1).trim();
            GuideTypeItem known = GuideCatalog.type(code);
            return new GuideTypeItem(code, name,
                    known == null ? groupOf(code) : known.group(),
                    known == null ? null : known.description());
        }
        Matcher codeName = CODE_AND_NAME.matcher(value);
        if (codeName.matches()) {
            String code = codeName.group(1);
            if (!PROPOSITION_CODES.contains(code) && !NON_PROPOSITION_CODES.contains(code)
                    && !RELATION_CODES.contains(code)) {
                return null;
            }
            String name = codeName.group(2);
            GuideTypeItem known = GuideCatalog.type(code);
            return new GuideTypeItem(code,
                    name == null || name.isBlank() ? (known == null ? code : known.name()) : name.trim(),
                    known == null ? groupOf(code) : known.group(),
                    known == null ? null : known.description());
        }
        return null;
    }

    private static String relationCode(String cell) {
        if (cell == null || !cell.contains("关系")) {
            return null;
        }
        Matcher matcher = RELATION_NAME_CODE.matcher(cell);
        if (matcher.find()) {
            String code = matcher.group(1);
            return RELATION_CODES.contains(code) ? code : null;
        }
        return relationCodeByName(cell, Map.of());
    }

    private static String relationCodeByName(String name, Map<String, GuideRelationItem> relations) {
        String value = name == null ? "" : name.trim();
        if (value.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, GuideRelationItem> entry : relations.entrySet()) {
            if (entry.getValue() != null && entry.getValue().name() != null
                    && value.equals(entry.getValue().name().trim())) {
                return entry.getKey();
            }
        }
        return RELATION_NAME_CODES.get(value);
    }

    private static boolean looksLikeDiagramRule(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.contains("实心圆") || text.contains("空心圆")
                || text.contains("矩形") || text.contains("有向")
                || text.contains("无向") || text.contains("“+”圆") || text.contains("+圆");
    }

    private static GuideEdgeRule edgeRule(String code, String methodText,
            GuideRelationItem relation) {
        String shape = "circle";
        String fill = "hollow";
        if (methodText.contains("实心圆")) {
            fill = "solid";
        } else if (methodText.contains("空心圆")) {
            fill = "hollow";
        } else if (methodText.contains("+")) {
            fill = "plus";
        }
        if (methodText.contains("矩形")) {
            shape = "square";
            fill = "slash";
        }
        boolean arrow = !methodText.contains("无向")
                && (methodText.contains("有向") || (relation != null && relation.arrow()));
        String lineStyle = relation == null ? "solid" : relation.lineStyle();
        String color = relation == null ? "#303133" : relation.color();
        String label = relation == null ? code : relation.name();
        return new GuideEdgeRule(lineStyle, arrow, color, shape, fill, label);
    }

    private static List<GuideTypeItem> orderTypes(
            java.util.Collection<GuideTypeItem> values, List<String> order) {
        List<GuideTypeItem> items = new ArrayList<>(values);
        items.sort((a, b) -> orderIndex(order, a.code()) - orderIndex(order, b.code()));
        return List.copyOf(items);
    }

    private static List<GuideRelationItem> orderRelations(java.util.Collection<GuideRelationItem> values) {
        List<GuideRelationItem> items = new ArrayList<>(values);
        items.sort((a, b) -> orderIndex(RELATION_ORDER, a.code()) - orderIndex(RELATION_ORDER, b.code()));
        return List.copyOf(items);
    }

    private static int orderIndex(List<String> order, String code) {
        int index = order.indexOf(code);
        return index < 0 ? Integer.MAX_VALUE : index;
    }

    private static String groupFromHeading(String heading, String code) {
        if (heading != null) {
            if (heading.contains("事实")) {
                return "事实";
            }
            if (heading.contains("规范")) {
                return code.startsWith("GM") ? "一般规范" : "个别规范";
            }
        }
        return groupOf(code);
    }

    private static String groupOf(String code) {
        String group = GuideCatalog.groupOf(code);
        return group == null ? "命题" : group;
    }

    private static boolean isNameLike(String value) {
        if (value == null || value.isBlank() || value.length() > 60) {
            return false;
        }
        String name = value.trim();
        return !name.equals("名称") && !name.equals("说明") && !name.equals("定义说明")
                && !name.equals("示例") && !name.equals("标志性表述") && !name.equals("代码");
    }

    private static boolean isDescription(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String description = value.trim();
        return !description.equals("说明") && !description.equals("定义说明")
                && !description.equals("示例") && !description.equals("标志性表述");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @Override
    public void ensureReadOnly(GuideVersion version) {
    }

    @Override
    public void registerReference(String objectType, String objectId, String version) {
    }

    private static final class Parsed {
        private final Map<String, GuideTypeItem> nonPropositions = new LinkedHashMap<>();
        private final Map<String, GuideTypeItem> propositions = new LinkedHashMap<>();
        private final Map<String, GuideRelationItem> relations = new LinkedHashMap<>();
        private final Map<String, GuideEdgeRule> edgeRules = new LinkedHashMap<>();
        private final List<String> legend = new ArrayList<>();
        private final java.util.Set<String> duplicateCodes = new java.util.TreeSet<>();
        private boolean found;

        private boolean isEmpty() {
            return !found && nonPropositions.isEmpty() && propositions.isEmpty() && relations.isEmpty();
        }

        private void addNonProposition(GuideTypeItem item) {
            addType(nonPropositions, item);
        }

        private void addProposition(GuideTypeItem item) {
            addType(propositions, item);
        }

        private void addType(Map<String, GuideTypeItem> target, GuideTypeItem item) {
            if (item == null || item.code() == null) {
                return;
            }
            GuideTypeItem existing = target.putIfAbsent(item.code(), item);
            if (existing != null && conflictingName(existing.name(), item.name())) {
                duplicateCodes.add(item.code());
            }
        }

        private void addRelationItem(GuideRelationItem item) {
            if (item == null || item.code() == null) {
                return;
            }
            GuideRelationItem existing = relations.putIfAbsent(item.code(), item);
            if (existing != null && conflictingName(existing.name(), item.name())) {
                duplicateCodes.add(item.code());
            }
        }

        /**
         * 同一个代码在“网格 + 编码表”里重复出现但名称一致属于正常；名称冲突才提示。
         * 真实指南会用更具体的中文名重复说明同一代码（如 SM 先叫“个别规范判断”，
         * 子类型表里叫“普通个别规范判断”），这种包含关系属于细化，不是冲突。
         */
        private static boolean conflictingName(String left, String right) {
            if (left == null || left.isBlank() || right == null || right.isBlank()) {
                return false;
            }
            String first = left.trim();
            String second = right.trim();
            if (first.equals(second)) {
                return false;
            }
            return !first.contains(second) && !second.contains(first);
        }

        private GuideParseResult toResult() {
            GuideContent content = toContent();
            int parsedCount = content.nonPropositionTypes().size()
                    + content.propositionTypes().size()
                    + content.relationTypes().size();
            List<String> warnings = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            if (parsedCount == 0) {
                errors.add("未从指南文件中解析到任何标签");
            } else {
                if (content.nonPropositionTypes().isEmpty()) {
                    errors.add("指南缺少非命题要素");
                }
                if (content.propositionTypes().isEmpty()) {
                    errors.add("指南缺少命题要素");
                }
                if (content.relationTypes().isEmpty()) {
                    errors.add("指南缺少关系类型");
                }
                boolean missingName = java.util.stream.Stream.concat(
                                content.nonPropositionTypes().stream(),
                                content.propositionTypes().stream())
                        .anyMatch(item -> item.name() == null || item.name().isBlank());
                if (missingName) {
                    warnings.add("部分标签缺少中文名，请核对后再保存");
                }
                if (content.diagramRules() == null || content.diagramRules().legend().isEmpty()) {
                    warnings.add("未解析到图示规则说明，可在保存前手工补充");
                }
            }
            if (!duplicateCodes.isEmpty()) {
                errors.add("标签代码重复：" + String.join("、", duplicateCodes));
            }
            return new GuideParseResult(content, parsedCount, List.copyOf(warnings), List.copyOf(errors));
        }

        private GuideContent toContent() {
            List<GuideTypeItem> nonPropTypes = orderTypes(nonPropositions.values(), NON_PROPOSITION_ORDER);
            List<GuideTypeItem> propTypes = orderTypes(propositions.values(), PROPOSITION_ORDER);
            List<GuideRelationItem> relationTypes = orderRelations(relations.values());

            Map<String, GuideNodeRule> nodes = new LinkedHashMap<>();
            for (GuideTypeItem item : propTypes) {
                GuideNodeRule known = GuideCatalog.diagramRules().nodes().get(item.code());
                nodes.put(item.code(), known == null
                        ? new GuideNodeRule("rect", "light", "#409eff", item.name())
                        : new GuideNodeRule(known.shape(), known.fill(), known.color(),
                                item.name() == null ? known.label() : item.name()));
            }
            Map<String, GuideEdgeRule> edges = new LinkedHashMap<>();
            for (GuideRelationItem relation : relationTypes) {
                GuideEdgeRule parsedRule = edgeRules.get(relation.code());
                if (parsedRule != null) {
                    edges.put(relation.code(), parsedRule);
                    continue;
                }
                GuideEdgeRule known = GuideCatalog.diagramRules().edges().get(relation.code());
                edges.put(relation.code(), known == null
                        ? new GuideEdgeRule(relation.lineStyle(), relation.arrow(), relation.color(),
                                "circle", "hollow", relation.name())
                        : new GuideEdgeRule(relation.lineStyle(), relation.arrow(), relation.color(),
                                known.nodeShape(), known.nodeFill(), relation.name()));
            }
            GuideDiagramRules rules = new GuideDiagramRules(
                    Map.copyOf(nodes), Map.copyOf(edges), List.copyOf(legend));
            return new GuideContent(nonPropTypes, propTypes, relationTypes, rules);
        }
    }

    private record ExtractedContent(List<List<String>> rows, List<String> paragraphs) {
    }
}
