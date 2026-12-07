package com.seii.legal.rule.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.rule.export.ExportRule;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class DefaultExportRule implements ExportRule {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TAB = "\t";

    public DefaultExportRule() {
    }

    @Override
    public String assemble(FinalVersion version, String selection) {
        boolean hasVersion = version != null;
        boolean both = selection != null
                && (selection.contains("两者") || selection.toLowerCase(Locale.ROOT).contains("both"));
        boolean diagram = both || wantsDiagram(selection);
        boolean data = both || wantsData(selection);
        if (!diagram && !data) {
            data = true;
            diagram = true;
        }
        List<String> parts = new ArrayList<>();
        if (data) {
            parts.add("标注数据：字符位置=" + value(hasVersion ? version.cutVersionId() : null)
                    + "；标签层级=" + value(hasVersion ? version.elementVersionId() : null)
                    + "；关系定义=" + value(hasVersion ? version.relationVersionId() : null)
                    + "；嵌套表达=" + value(hasVersion ? version.relationVersionId() : null));
        }
        if (diagram) {
            parts.add("论证图示：" + value(hasVersion ? version.diagramId() : null));
        }
        return String.join("\n", parts);
    }

    @Override
    public String toJson(FinalVersion version) {
        ObjectNode root = OBJECT_MAPPER.createObjectNode();
        if (version == null) {
            return root.toString();
        }
        root.put("taskName", value(version.taskId()));
        root.put("taskId", value(version.taskId()));
        root.put("documentId", value(version.documentId()));
        root.put("guideVersion", value(version.guideVersion()));
        ArrayNode documents = root.putArray("documents");
        if (!blank(version.documentId())) {
            documents.add(version.documentId());
        }
        ArrayNode submissions = root.putArray("submissions");
        if (!blank(version.confirmedBy())) {
            ObjectNode submission = submissions.addObject();
            submission.put("submissionId", version.confirmedBy());
            submission.put("submittedAt", value(version.confirmedAt()));
        }
        ObjectNode detail = root.putObject("finalVersion");
        detail.put("finalVersionId", value(version.finalVersionId()));
        detail.put("taskId", value(version.taskId()));
        detail.put("documentId", value(version.documentId()));
        detail.put("roundId", value(version.roundId()));
        detail.put("versionType", version.versionType() == null ? "" : version.versionType().name());
        detail.put("cutVersionId", value(version.cutVersionId()));
        detail.put("elementVersionId", value(version.elementVersionId()));
        detail.put("relationVersionId", value(version.relationVersionId()));
        detail.put("diagramId", value(version.diagramId()));
        detail.put("guideVersion", value(version.guideVersion()));
        detail.put("confirmedBy", value(version.confirmedBy()));
        detail.put("confirmedAt", value(version.confirmedAt()));
        detail.put("status", value(version.status()));
        ObjectNode positions = root.putObject("positions");
        positions.put("cutVersionId", value(version.cutVersionId()));
        ObjectNode tags = root.putObject("tags");
        tags.put("elementVersionId", value(version.elementVersionId()));
        tags.put("status", value(version.status()));
        ObjectNode relations = root.putObject("relations");
        relations.put("relationVersionId", value(version.relationVersionId()));
        ObjectNode nesting = root.putObject("nesting");
        nesting.put("relationVersionId", value(version.relationVersionId()));
        try {
            return OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root);
        } catch (Exception exception) {
            return root.toString();
        }
    }

    @Override
    public String toExcel(FinalVersion version) {
        StringBuilder builder = new StringBuilder();
        builder.append("类型").append(TAB).append("对象").append(TAB).append("值").append('\n');
        if (version == null) {
            return builder.toString();
        }
        appendRow(builder, "任务名称", "任务", version.taskId());
        appendRow(builder, "指南版本", "指南", version.guideVersion());
        appendRow(builder, "最终版本", "版本", version.finalVersionId());
        appendRow(builder, "文书", "文书标识", version.documentId());
        appendRow(builder, "提交", "提交标识", version.confirmedBy());
        appendRow(builder, "切分", "字符位置", version.cutVersionId());
        appendRow(builder, "命题", "命题列表", version.elementVersionId());
        appendRow(builder, "标签", "标签层级", version.elementVersionId());
        appendRow(builder, "关系", "关系列表", version.relationVersionId());
        appendRow(builder, "图示", "图示结构", version.diagramId());
        return builder.toString();
    }

    @Override
    public boolean fileNameExists(String fileName, List<String> existing) {
        if (blank(fileName) || existing == null) {
            return false;
        }
        String target = fileName.trim();
        for (String item : existing) {
            if (item != null && target.equalsIgnoreCase(item.trim())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public ImportPreview parseImport(byte[] file, String currentGuideVersion) {
        if (file == null || file.length == 0) {
            return new ImportPreview("", 0, 0, false, List.of("导入文件为空"));
        }
        String content = new String(file, StandardCharsets.UTF_8);
        if (!content.isEmpty() && content.charAt(0) == '\uFEFF') {
            content = content.substring(1);
        }
        if (content.isBlank()) {
            return new ImportPreview("", 0, 0, false, List.of("导入文件为空"));
        }
        String trimmed = content.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return parseJson(trimmed, currentGuideVersion);
        }
        return parseDelimited(content, currentGuideVersion);
    }

    private ImportPreview parseJson(String content, String currentGuideVersion) {
        JsonNode root;
        try {
            root = OBJECT_MAPPER.readTree(content);
        } catch (Exception exception) {
            return new ImportPreview("", 0, 0, false, List.of("JSON 格式错误"));
        }
        if (root == null || !root.isObject()) {
            return new ImportPreview("", 0, 0, false, List.of("JSON 格式错误"));
        }
        JsonNode version = root.path("finalVersion");
        String taskName = firstText(root, "taskName", "task", "name");
        if (blank(taskName)) {
            taskName = firstText(version, "taskName", "task", "name");
        }
        if (blank(taskName)) {
            taskName = firstText(root, "taskId");
        }
        if (blank(taskName)) {
            taskName = firstText(version, "taskId");
        }
        if (blank(taskName)) {
            taskName = "导入任务";
        }
        String guideVersion = firstText(root, "guideVersion", "guide");
        if (blank(guideVersion)) {
            guideVersion = firstText(version, "guideVersion", "guide");
        }
        int documentCount = countArray(root.path("documents"));
        if (documentCount == 0) {
            documentCount = intValue(root, "documentCount");
        }
        if (documentCount == 0 && !blank(firstText(root, "documentId"))) {
            documentCount = 1;
        }
        if (documentCount == 0 && !blank(firstText(version, "documentId"))) {
            documentCount = 1;
        }
        int submissionCount = countArray(root.path("submissions"));
        if (submissionCount == 0) {
            submissionCount = intValue(root, "submissionCount");
        }
        if (submissionCount == 0 && !blank(firstText(version, "confirmedBy"))) {
            submissionCount = 1;
        }
        List<String> errors = new ArrayList<>();
        boolean guideVersionMatch = guideVersionMatch(guideVersion, currentGuideVersion, errors);
        if (documentCount == 0) {
            errors.add("缺少文书");
        }
        if (submissionCount == 0) {
            errors.add("缺少提交记录");
        }
        return new ImportPreview(taskName, documentCount, submissionCount, guideVersionMatch, errors);
    }

    private ImportPreview parseDelimited(String content, String currentGuideVersion) {
        String[] lines = content.split("\\r?\\n", -1);
        List<String> rows = new ArrayList<>();
        for (String line : lines) {
            if (line != null && !line.trim().isEmpty()) {
                rows.add(line);
            }
        }
        if (rows.isEmpty()) {
            return new ImportPreview("", 0, 0, false, List.of("导入文件为空"));
        }
        char delimiter = delimiter(rows);
        List<String> headerCells = cells(rows.get(0), delimiter);
        Map<String, Integer> header = header(headerCells);
        boolean hasHeader = !header.isEmpty();
        Set<String> documentIds = new LinkedHashSet<>();
        Set<String> submissionIds = new LinkedHashSet<>();
        String taskName = "";
        String guideVersion = "";
        int documentCount = 0;
        int submissionCount = 0;
        int dataRows = 0;
        int start = hasHeader ? 1 : 0;
        for (int index = start; index < rows.size(); index++) {
            List<String> values = cells(rows.get(index), delimiter);
            if (allBlank(values)) {
                continue;
            }
            dataRows++;
            if (hasHeader) {
                String type = cell(values, header, "类型", "type");
                String object = cell(values, header, "对象", "object", "项目");
                String value = cell(values, header, "值", "value", "内容");
                taskName = firstNonBlank(taskName, cell(values, header, "任务名称", "taskname", "任务"),
                        matches(type, "任务名称", "taskname") ? firstNonBlank(value, object) : null);
                guideVersion = firstNonBlank(guideVersion,
                        cell(values, header, "指南版本", "guideversion", "guide", "指南"),
                        matches(type, "指南版本", "guideversion", "guide") ? firstNonBlank(value, object) : null);
                int documents = parseCount(cell(values, header, "文书数", "documentcount"));
                int submissions = parseCount(cell(values, header, "提交数", "submissioncount"));
                if (documents > 0) {
                    documentCount += documents;
                }
                if (submissions > 0) {
                    submissionCount += submissions;
                }
                String documentId = cell(values, header, "文书标识", "文书", "documentid", "document");
                if (!blank(documentId)) {
                    documentIds.add(documentId);
                }
                String submissionId = cell(values, header, "提交标识", "提交", "submissionid", "submission");
                if (!blank(submissionId)) {
                    submissionIds.add(submissionId);
                }
                if (!blank(type)) {
                    if (matches(type, "任务名称", "taskname")) {
                        taskName = firstNonBlank(taskName, firstNonBlank(value, object));
                    } else if (matches(type, "指南版本", "guideversion", "guide")) {
                        guideVersion = firstNonBlank(guideVersion, firstNonBlank(value, object));
                    } else if (matches(type, "文书", "document")) {
                        String id = firstNonBlank(value, object);
                        if (blank(id)) {
                            documentCount++;
                        } else {
                            documentIds.add(id);
                        }
                    } else if (matches(type, "提交", "submission")) {
                        String id = firstNonBlank(value, object);
                        if (blank(id)) {
                            submissionCount++;
                        } else {
                            submissionIds.add(id);
                        }
                    }
                }
            } else {
                String type = cell(values, 0);
                String object = cell(values, 1);
                String value = cell(values, 2);
                if (matches(type, "任务名称", "taskname")) {
                    taskName = firstNonBlank(taskName, firstNonBlank(value, object));
                } else if (matches(type, "指南版本", "guideversion", "guide")) {
                    guideVersion = firstNonBlank(guideVersion, firstNonBlank(value, object));
                } else if (matches(type, "文书", "document")) {
                    String id = firstNonBlank(value, object);
                    if (blank(id)) {
                        documentCount++;
                    } else {
                        documentIds.add(id);
                    }
                } else if (matches(type, "提交", "submission")) {
                    String id = firstNonBlank(value, object);
                    if (blank(id)) {
                        submissionCount++;
                    } else {
                        submissionIds.add(id);
                    }
                }
            }
            if (dataRows > 100000) {
                break;
            }
        }
        documentCount += documentIds.size();
        submissionCount += submissionIds.size();
        if (blank(taskName)) {
            taskName = "导入任务";
        }
        List<String> errors = new ArrayList<>();
        if (dataRows == 0) {
            errors.add("文件格式无法识别");
        }
        boolean guideVersionMatch = guideVersionMatch(guideVersion, currentGuideVersion, errors);
        if (documentCount == 0) {
            errors.add("缺少文书");
        }
        if (submissionCount == 0) {
            errors.add("缺少提交记录");
        }
        return new ImportPreview(taskName, documentCount, submissionCount, guideVersionMatch, errors);
    }

    private boolean guideVersionMatch(String guideVersion, String current, List<String> errors) {
        if (blank(guideVersion)) {
            errors.add("缺少指南版本");
            return false;
        }
        if (blank(current)) {
            return true;
        }
        boolean match = guideVersion.trim().equalsIgnoreCase(current.trim());
        if (!match) {
            errors.add("指南版本不一致");
        }
        return match;
    }

    private char delimiter(List<String> rows) {
        int tabs = 0;
        int commas = 0;
        for (int index = 0; index < Math.min(rows.size(), 5); index++) {
            String row = rows.get(index);
            tabs += count(row, '\t');
            commas += count(row, ',');
        }
        return tabs >= commas ? '\t' : ',';
    }

    private int count(String value, char target) {
        int result = 0;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) == target) {
                result++;
            }
        }
        return result;
    }

    private List<String> cells(String line, char delimiter) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int index = 0; index < line.length(); index++) {
            char value = line.charAt(index);
            if (quoted) {
                if (value == '"') {
                    if (index + 1 < line.length() && line.charAt(index + 1) == '"') {
                        current.append('"');
                        index++;
                    } else {
                        quoted = false;
                    }
                } else {
                    current.append(value);
                }
                continue;
            }
            if (value == '"') {
                quoted = true;
                continue;
            }
            if (value == delimiter) {
                result.add(current.toString().trim());
                current.setLength(0);
                continue;
            }
            current.append(value);
        }
        result.add(current.toString().trim());
        return result;
    }

    private Map<String, Integer> header(List<String> cells) {
        Map<String, Integer> result = new HashMap<>();
        for (int index = 0; index < cells.size(); index++) {
            String key = cells.get(index) == null ? "" : cells.get(index).trim().toLowerCase(Locale.ROOT);
            if (!key.isEmpty()) {
                result.putIfAbsent(key, index);
            }
        }
        if (result.containsKey("类型") || result.containsKey("type")
                || result.containsKey("任务名称") || result.containsKey("taskname")
                || result.containsKey("指南版本") || result.containsKey("guideversion")
                || result.containsKey("文书数") || result.containsKey("documentcount")
                || result.containsKey("提交标识") || result.containsKey("submissionid")) {
            return result;
        }
        return Map.of();
    }

    private String cell(List<String> values, Map<String, Integer> header, String... names) {
        for (String name : names) {
            Integer index = header.get(name.toLowerCase(Locale.ROOT));
            if (index != null) {
                return cell(values, index);
            }
        }
        return null;
    }

    private String cell(List<String> values, int index) {
        if (index < 0 || index >= values.size()) {
            return null;
        }
        String value = values.get(index);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean allBlank(List<String> values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return false;
            }
        }
        return true;
    }

    private int parseCount(String value) {
        if (blank(value)) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private int countArray(JsonNode node) {
        return node != null && node.isArray() ? node.size() : 0;
    }

    private int intValue(JsonNode node, String field) {
        if (node == null || !node.has(field)) {
            return 0;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return 0;
        }
        if (value.isInt() || value.isLong()) {
            return Math.max(0, value.asInt());
        }
        return parseCount(value.asText());
    }

    private String firstText(JsonNode node, String... fields) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && !value.isNull() && !value.asText().isBlank()) {
                return value.asText().trim();
            }
        }
        return null;
    }

    private boolean matches(String value, String... parts) {
        if (blank(value)) {
            return false;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (String part : parts) {
            if (normalized.equals(part.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (!blank(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private boolean wantsDiagram(String selection) {
        if (blank(selection)) {
            return false;
        }
        String value = selection.trim().toLowerCase(Locale.ROOT);
        return value.contains("图示") || value.contains("diagram") || value.contains("graph")
                || value.contains("png") || value.contains("jpg") || value.contains("svg")
                || value.contains("两者") || value.contains("both");
    }

    private boolean wantsData(String selection) {
        if (blank(selection)) {
            return false;
        }
        String value = selection.trim().toLowerCase(Locale.ROOT);
        return value.contains("标注") || value.contains("数据") || value.contains("data")
                || value.contains("json") || value.contains("excel") || value.contains("两者")
                || value.contains("both");
    }

    private void appendRow(StringBuilder builder, String type, String object, String value) {
        builder.append(clean(type)).append(TAB)
                .append(clean(object)).append(TAB)
                .append(clean(value)).append('\n');
    }

    private String clean(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }

    private String value(Object value) {
        return value == null ? "" : clean(value.toString());
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
