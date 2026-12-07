package com.seii.legal.rule.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.rule.export.ExportRule;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Component;

@Component
public class DefaultExportRule implements ExportRule {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TAB = "\t";
    private static final String FORMAT_VERSION = "1.0";
    private static final String ZIP_MAGIC_ERROR = "仅支持 ZIP 导出包";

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
    public byte[] toPackage(ExportPackageContext context) {
        if (context == null) {
            return new byte[0];
        }
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            writeEntry(zip, "manifest.json", manifest(context));
            writeEntry(zip, "annotations.tsv", annotationsTsv(context));
            writeEntry(zip, "annotations.json", annotationsJson(context));
            writeEntry(zip, "guide.json", guideJson(context));
            writeEntry(zip, "diagrams/README.txt", diagramsReadme(context));
            String diagramId = context.version() == null ? null : context.version().diagramId();
            if (!blank(diagramId)) {
                ObjectNode diagram = OBJECT_MAPPER.createObjectNode();
                diagram.put("diagramId", diagramId.trim());
                diagram.put("message", "导出层仅保存图示标识，渲染文件请从标注界面重新导出");
                writeEntry(zip, "diagrams/diagram-" + safeName(diagramId) + ".json", pretty(diagram));
            }
            zip.finish();
            return output.toByteArray();
        } catch (IOException exception) {
            return new byte[0];
        }
    }

    private String manifest(ExportPackageContext context) {
        ObjectNode root = OBJECT_MAPPER.createObjectNode();
        root.put("formatVersion", FORMAT_VERSION);
        root.put("format", "legal-export-zip");
        root.put("taskId", value(context.taskId()));
        root.put("taskName", value(context.taskName()));
        root.put("guideVersion", value(context.guideVersion()));
        root.put("documentId", value(context.documentId()));
        root.put("documentTitle", value(context.documentTitle()));
        root.put("exportedAt", value(context.exportedAt()));
        root.put("selection", value(context.content()));
        root.put("dataFormat", value(context.dataFormat()));
        root.put("diagramFormat", value(context.diagramFormat()));
        ArrayNode documents = root.putArray("documents");
        if (context.documentIds() != null) {
            for (String documentId : context.documentIds()) {
                if (blank(documentId)) {
                    continue;
                }
                ObjectNode document = documents.addObject();
                document.put("documentId", documentId.trim());
                if (!blank(context.documentTitle())) {
                    document.put("title", context.documentTitle().trim());
                }
            }
        }
        ArrayNode annotators = root.putArray("annotators");
        if (context.annotators() != null) {
            for (Annotator annotator : context.annotators()) {
                if (annotator == null) {
                    continue;
                }
                ObjectNode node = annotators.addObject();
                node.put("id", value(annotator.id()));
                node.put("name", value(annotator.name()));
            }
        }
        ObjectNode arbiter = root.putObject("arbiter");
        if (context.arbiter() != null) {
            arbiter.put("id", value(context.arbiter().id()));
            arbiter.put("name", value(context.arbiter().name()));
        } else {
            arbiter.put("id", "");
            arbiter.put("name", "");
        }
        return pretty(root);
    }

    private String annotationsTsv(ExportPackageContext context) {
        StringBuilder builder = new StringBuilder();
        builder.append("类型").append(TAB).append("对象").append(TAB).append("值").append('\n');
        FinalVersion version = context.version();
        appendRow(builder, "任务名称", "任务", context.taskName());
        appendRow(builder, "任务标识", "任务", context.taskId());
        appendRow(builder, "指南版本", "指南", context.guideVersion());
        if (context.documentIds() != null) {
            for (String documentId : context.documentIds()) {
                if (blank(documentId)) {
                    continue;
                }
                appendRow(builder, "文书", firstNonBlank(context.documentTitle(), documentId), documentId);
            }
        }
        if (context.annotators() != null) {
            for (Annotator annotator : context.annotators()) {
                if (annotator != null && !blank(annotator.id())) {
                    appendRow(builder, "标注员", firstNonBlank(annotator.name(), annotator.id()),
                            annotator.id());
                }
            }
        }
        if (context.arbiter() != null && !blank(context.arbiter().id())) {
            appendRow(builder, "裁定员", firstNonBlank(context.arbiter().name(), context.arbiter().id()),
                    context.arbiter().id());
        }
        if (version != null) {
            appendRow(builder, "最终版本", "版本", version.finalVersionId());
            appendRow(builder, "文书", "文书标识", version.documentId());
            appendRow(builder, "提交", "提交标识", version.confirmedBy());
            appendRow(builder, "切分", "字符位置", version.cutVersionId());
            appendRow(builder, "命题", "命题列表", version.elementVersionId());
            appendRow(builder, "标签", "标签层级", version.elementVersionId());
            appendRow(builder, "关系", "关系列表", version.relationVersionId());
            appendRow(builder, "图示", "图示结构", version.diagramId());
        }
        return builder.toString();
    }

    private String annotationsJson(ExportPackageContext context) {
        ObjectNode root;
        try {
            JsonNode parsed = OBJECT_MAPPER.readTree(toJson(context.version()));
            root = parsed != null && parsed.isObject() ? (ObjectNode) parsed : OBJECT_MAPPER.createObjectNode();
        } catch (Exception exception) {
            root = OBJECT_MAPPER.createObjectNode();
        }
        root.put("formatVersion", FORMAT_VERSION);
        root.put("taskId", value(context.taskId()));
        root.put("taskName", value(context.taskName()));
        root.put("guideVersion", value(context.guideVersion()));
        root.put("documentId", value(context.documentId()));
        root.put("documentTitle", value(context.documentTitle()));
        root.put("exportedAt", value(context.exportedAt()));
        ArrayNode documents = root.putArray("documentIds");
        if (context.documentIds() != null) {
            for (String documentId : context.documentIds()) {
                if (!blank(documentId)) {
                    documents.add(documentId.trim());
                }
            }
        }
        ArrayNode annotators = root.putArray("annotators");
        if (context.annotators() != null) {
            for (Annotator annotator : context.annotators()) {
                if (annotator == null) {
                    continue;
                }
                ObjectNode node = annotators.addObject();
                node.put("id", value(annotator.id()));
                node.put("name", value(annotator.name()));
            }
        }
        ObjectNode arbiter = root.putObject("arbiter");
        if (context.arbiter() != null) {
            arbiter.put("id", value(context.arbiter().id()));
            arbiter.put("name", value(context.arbiter().name()));
        }
        return pretty(root);
    }

    private String guideJson(ExportPackageContext context) {
        ObjectNode root = OBJECT_MAPPER.createObjectNode();
        root.put("version", value(context.guideVersion()));
        GuideVersion guide = context.guide();
        root.put("available", guide != null);
        if (guide != null) {
            root.put("scope", value(guide.scope()));
            root.put("importedAt", value(guide.importedAt()));
            root.put("operatorId", value(guide.operatorId()));
            root.put("status", value(guide.status()));
            root.put("fileId", value(guide.fileId()));
            root.put("diagramRules", value(guide.diagramRules()));
            root.set("nonPropositionTypes", textArray(guide.nonPropositionTypes()));
            root.set("propositionTypes", textArray(guide.propositionTypes()));
            root.set("relationTypes", textArray(guide.relationTypes()));
        }
        return pretty(root);
    }

    private String diagramsReadme(ExportPackageContext context) {
        StringBuilder builder = new StringBuilder();
        builder.append("本导出包中的图示目录\n");
        builder.append("====================\n\n");
        String diagramId = context.version() == null ? null : context.version().diagramId();
        if (blank(diagramId)) {
            builder.append("该任务没有图示数据。\n");
        } else {
            builder.append("图示标识：").append(diagramId.trim()).append('\n');
            builder.append("图示详情（节点、边、布局）见 annotations.json 的 finalVersion/diagram 字段。\n");
            builder.append("如需位图或 SVG 图片，请在标注界面重新生成图示后导出。\n");
        }
        return builder.toString();
    }

    private ArrayNode textArray(List<String> values) {
        ArrayNode array = OBJECT_MAPPER.createArrayNode();
        if (values != null) {
            for (String value : values) {
                if (value != null) {
                    array.add(value);
                }
            }
        }
        return array;
    }

    private void writeEntry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private String pretty(JsonNode node) {
        try {
            return OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(node);
        } catch (Exception exception) {
            return node == null ? "{}" : node.toString();
        }
    }

    private String safeName(String value) {
        String normalized = value == null ? "" : value.trim();
        return normalized.replaceAll("[^\\w\\-.]", "_");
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
        if (!isZip(file)) {
            return new ImportPreview("", 0, 0, false, List.of(ZIP_MAGIC_ERROR));
        }
        Map<String, byte[]> entries = readZip(file);
        if (entries.isEmpty()) {
            return new ImportPreview("", 0, 0, false, List.of("ZIP 导出包为空或已损坏"));
        }
        String manifestText = textEntry(entries, "manifest.json");
        if (blank(manifestText)) {
            return new ImportPreview("", 0, 0, false, List.of("导出包缺少 manifest.json"));
        }
        JsonNode manifest;
        try {
            manifest = OBJECT_MAPPER.readTree(manifestText);
        } catch (Exception exception) {
            return new ImportPreview("", 0, 0, false, List.of("manifest.json 格式错误"));
        }
        if (manifest == null || !manifest.isObject()) {
            return new ImportPreview("", 0, 0, false, List.of("manifest.json 格式错误"));
        }
        return parsePackage(manifest, entries, currentGuideVersion);
    }

    private ImportPreview parsePackage(
            JsonNode manifest, Map<String, byte[]> entries, String currentGuideVersion) {
        JsonNode annotations = optionalJson(entries, "annotations.json");
        String annotationsTsv = textEntry(entries, "annotations.tsv");

        ImportPreview jsonFallback = annotations == null
                ? null : parseJson(annotations.toString(), currentGuideVersion);
        ImportPreview tsvFallback = null;
        if (!blank(annotationsTsv)) {
            String content = annotationsTsv;
            if (!content.isEmpty() && content.charAt(0) == '\uFEFF') {
                content = content.substring(1);
            }
            tsvFallback = parseDelimited(content, currentGuideVersion);
        }

        List<String> warnings = new ArrayList<>();
        String formatVersion = firstText(manifest, "formatVersion");
        if (blank(formatVersion)) {
            warnings.add("导出包未标注格式版本");
        }
        String taskId = firstText(manifest, "taskId");
        String taskName = firstText(manifest, "taskName");
        if (blank(taskName)) {
            taskName = firstText(manifest, "name");
        }
        if (blank(taskName) && jsonFallback != null) {
            taskName = jsonFallback.taskName();
        }
        if (blank(taskName) && tsvFallback != null) {
            taskName = tsvFallback.taskName();
        }
        if (blank(taskName)) {
            taskName = blank(taskId) ? "导入任务" : taskId;
        }
        if (blank(taskId) && jsonFallback != null) {
            taskId = jsonFallback.taskId();
        }

        String guideVersion = firstText(manifest, "guideVersion", "guide");
        if (blank(guideVersion) && annotations != null) {
            guideVersion = firstText(annotations, "guideVersion");
            if (blank(guideVersion)) {
                guideVersion = firstText(annotations.path("finalVersion"), "guideVersion");
            }
        }

        List<String> documentIds = new ArrayList<>();
        collectDocumentIds(manifest, documentIds);
        if (annotations != null) {
            collectDocumentIds(annotations, documentIds);
        }
        String documentId = firstText(manifest, "documentId");
        if (blank(documentId) && annotations != null) {
            documentId = firstNonBlank(firstText(annotations, "documentId"),
                    firstText(annotations.path("finalVersion"), "documentId"));
        }
        if (blank(documentId) && !documentIds.isEmpty()) {
            documentId = documentIds.get(0);
        }
        String documentTitle = firstText(manifest, "documentTitle");
        if (blank(documentTitle) && annotations != null) {
            documentTitle = firstText(annotations, "documentTitle");
        }

        List<String> annotatorIds = new ArrayList<>();
        List<String> annotatorNames = new ArrayList<>();
        collectAnnotators(manifest, annotatorIds, annotatorNames);
        if (annotatorIds.isEmpty() && annotations != null) {
            collectAnnotators(annotations, annotatorIds, annotatorNames);
        }
        JsonNode arbiter = manifest.get("arbiter");
        String arbiterId = null;
        String arbiterName = null;
        if (arbiter != null && arbiter.isObject()) {
            arbiterId = firstText(arbiter, "id", "arbiterId", "accountId");
            arbiterName = firstText(arbiter, "name", "arbiterName");
        } else if (arbiter != null && !arbiter.isNull()) {
            arbiterId = arbiter.asText();
            arbiterName = arbiterId;
        }
        if (blank(arbiterId)) {
            arbiterId = firstText(manifest, "arbiterId");
        }
        if (blank(arbiterName)) {
            arbiterName = firstText(manifest, "arbiterName");
        }

        int documentCount = Math.max(documentIds.size(), intValue(manifest, "documentCount"));
        if (documentCount == 0 && jsonFallback != null) {
            documentCount = jsonFallback.documentCount();
        }
        if (documentCount == 0 && tsvFallback != null) {
            documentCount = tsvFallback.documentCount();
        }
        if (documentCount == 0 && !blank(documentId)) {
            documentCount = 1;
        }

        int submissionCount = intValue(manifest, "submissionCount");
        if (submissionCount == 0 && jsonFallback != null) {
            submissionCount = jsonFallback.submissionCount();
        }
        if (submissionCount == 0 && tsvFallback != null) {
            submissionCount = tsvFallback.submissionCount();
        }
        if (submissionCount == 0 && annotations != null
                && !blank(firstText(annotations.path("finalVersion"), "confirmedBy"))) {
            submissionCount = 1;
        }

        List<String> errors = new ArrayList<>();
        boolean guideVersionMatch = compareGuideVersion(guideVersion, currentGuideVersion, warnings);
        if (blank(guideVersion)) {
            errors.add("缺少指南版本");
        }
        if (documentCount == 0) {
            errors.add("缺少文书");
        }
        if (submissionCount == 0) {
            errors.add("缺少提交记录");
        }
        String exportedAt = firstText(manifest, "exportedAt");
        return new ImportPreview(taskName, documentCount, submissionCount, guideVersionMatch, errors,
                taskId, guideVersion, currentGuideVersion, documentId, documentTitle, documentIds,
                annotatorIds, annotatorNames, arbiterId, arbiterName, exportedAt, warnings);
    }

    private boolean compareGuideVersion(String guideVersion, String current, List<String> warnings) {
        if (blank(guideVersion)) {
            return false;
        }
        if (blank(current)) {
            warnings.add("当前没有可用的指南版本，无法校验导出包的指南版本");
            return false;
        }
        boolean match = guideVersion.trim().equalsIgnoreCase(current.trim());
        if (!match) {
            warnings.add("指南版本不一致：导出包为 " + guideVersion.trim() + "，当前为 " + current.trim());
        }
        return match;
    }

    private boolean isZip(byte[] file) {
        if (file.length < 4) {
            return false;
        }
        if (file[0] != 0x50 || file[1] != 0x4B) {
            return false;
        }
        return (file[2] == 0x03 && file[3] == 0x04)
                || (file[2] == 0x05 && file[3] == 0x06)
                || (file[2] == 0x07 && file[3] == 0x08);
    }

    private Map<String, byte[]> readZip(byte[] file) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(
                new ByteArrayInputStream(file), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                entries.put(entry.getName(), zip.readAllBytes());
            }
        } catch (IOException exception) {
            return Map.of();
        }
        return entries;
    }

    private String textEntry(Map<String, byte[]> entries, String name) {
        byte[] content = findEntry(entries, name);
        return content == null ? null : new String(content, StandardCharsets.UTF_8);
    }

    private JsonNode optionalJson(Map<String, byte[]> entries, String name) {
        String content = textEntry(entries, name);
        if (blank(content)) {
            return null;
        }
        try {
            JsonNode node = OBJECT_MAPPER.readTree(content);
            return node != null && node.isObject() ? node : null;
        } catch (Exception exception) {
            return null;
        }
    }

    private byte[] findEntry(Map<String, byte[]> entries, String name) {
        byte[] exact = entries.get(name);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String key = entry.getKey();
            if (key != null && (key.endsWith("/" + name) || key.equalsIgnoreCase(name))) {
                return entry.getValue();
            }
        }
        return null;
    }

    private void collectDocumentIds(JsonNode node, List<String> target) {
        if (node == null || !node.isObject()) {
            return;
        }
        addId(target, firstText(node, "documentId"));
        addAllIds(target, node.get("documentIds"));
        JsonNode documents = node.get("documents");
        if (documents != null && documents.isArray()) {
            for (JsonNode document : documents) {
                if (document == null || document.isNull()) {
                    continue;
                }
                if (document.isTextual()) {
                    addId(target, document.asText());
                } else {
                    addId(target, firstNonBlank(firstText(document, "documentId"),
                            firstText(document, "id")));
                }
            }
        }
        JsonNode finalVersion = node.get("finalVersion");
        if (finalVersion != null && finalVersion.isObject()) {
            addId(target, firstText(finalVersion, "documentId"));
        }
    }

    private void addAllIds(List<String> target, JsonNode node) {
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && item.isTextual()) {
                    addId(target, item.asText());
                }
            }
        }
    }

    private void addId(List<String> target, String value) {
        if (!blank(value) && !target.contains(value.trim())) {
            target.add(value.trim());
        }
    }

    private void collectAnnotators(JsonNode node, List<String> ids, List<String> names) {
        if (node == null || !node.isObject()) {
            return;
        }
        JsonNode annotators = node.get("annotators");
        if (annotators == null || !annotators.isArray()) {
            return;
        }
        for (JsonNode annotator : annotators) {
            if (annotator == null || annotator.isNull()) {
                continue;
            }
            String id;
            String name;
            if (annotator.isTextual()) {
                id = annotator.asText();
                name = id;
            } else {
                id = firstNonBlank(firstText(annotator, "id", "annotatorId", "accountId"),
                        firstText(annotator, "name", "annotatorName"));
                name = firstNonBlank(firstText(annotator, "name", "annotatorName"), id);
            }
            if (blank(id)) {
                continue;
            }
            if (!ids.contains(id.trim())) {
                ids.add(id.trim());
                names.add(blank(name) ? id.trim() : name.trim());
            }
        }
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
