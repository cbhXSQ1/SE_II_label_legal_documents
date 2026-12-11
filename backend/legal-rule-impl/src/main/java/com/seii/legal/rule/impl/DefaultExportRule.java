package com.seii.legal.rule.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.seii.legal.common.xlsx.XlsxSheetWriter;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.FinalVersion;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.rule.export.ExportRule;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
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
    private static final String FORMAT_VERSION = "1.1";
    private static final String EXPORT_FORMAT = "legal-export-zip";
    private static final String ZIP_MAGIC_ERROR = "仅支持 ZIP 导出包";
    private static final String FINGERPRINT_SEPARATOR = "\u0001";
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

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
    public String toJson(ExportPackageContext context) {
        if (context == null) {
            return "{}";
        }
        return pretty(annotationsNode(context));
    }

    @Override
    public String toExcel(ExportPackageContext context) {
        StringBuilder builder = new StringBuilder();
        for (List<String> row : table(context)) {
            for (int index = 0; index < row.size(); index++) {
                if (index > 0) {
                    builder.append(TAB);
                }
                builder.append(clean(row.get(index)));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    @Override
    public byte[] toPackage(ExportPackageContext context) {
        if (context == null) {
            return new byte[0];
        }
        DataSelection selection = DataSelection.of(context.dataFormat());
        boolean includeData = wantsData(context.content());
        boolean includeDiagram = wantsDiagram(context.content());
        if (!includeData && !includeDiagram) {
            includeData = true;
            includeDiagram = true;
        }
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            writeEntry(zip, "manifest.json", manifest(context, selection));
            if (includeData && selection.includesExcel()) {
                writeBytes(zip, "annotations.xlsx",
                        XlsxSheetWriter.write("标注数据", table(context)));
                // 机器可读的表格副本：XLSX 用于人工查看，TSV 用于再次导入时稳定解析。
                writeEntry(zip, "annotations.tsv", toExcel(context));
            }
            if (includeData && selection.includesJson()) {
                writeEntry(zip, "annotations.json", toJson(context));
            }
            writeEntry(zip, "guide.json", guideJson(context));
            if (includeDiagram) {
                writeEntry(zip, "diagrams/README.txt", diagramsReadme(context));
                Diagram diagram = context.diagram();
                String diagramId = diagram != null && !blank(diagram.diagramId())
                        ? diagram.diagramId()
                        : (context.version() == null ? null : context.version().diagramId());
                if (!blank(diagramId)) {
                    String safeId = safeName(diagramId);
                    // 保留机器可读的 JSON 布局，同时按用户选择的格式输出图片。
                    writeEntry(zip, "diagrams/diagram-" + safeId + ".json",
                            pretty(diagramNode(context)));
                    String format = diagramFormat(context.diagramFormat());
                    String layout = diagram == null ? null : diagram.layout();
                    List<String> nodes = diagram == null ? List.of() : safeList(diagram.nodes());
                    List<String> edges = diagram == null ? List.of() : safeList(diagram.edges());
                    String title = "法律论证结构图示（" + value(context.taskId()) + "）";
                    byte[] image = switch (format) {
                        case "svg" -> DiagramImageRenderer.toSvg(layout, nodes, edges, title)
                                .getBytes(StandardCharsets.UTF_8);
                        case "jpg" -> DiagramImageRenderer.toJpg(layout, nodes, edges, title);
                        default -> DiagramImageRenderer.toPng(layout, nodes, edges, title);
                    };
                    if (image.length > 0) {
                        writeBytes(zip, "diagrams/diagram-" + safeId + "." + format, image);
                    }
                }
            }
            zip.finish();
            return output.toByteArray();
        } catch (IOException exception) {
            return new byte[0];
        }
    }

    private String manifest(ExportPackageContext context, DataSelection selection) {
        ObjectNode root = OBJECT_MAPPER.createObjectNode();
        root.put("formatVersion", FORMAT_VERSION);
        root.put("format", EXPORT_FORMAT);
        root.put("taskId", value(context.taskId()));
        root.put("taskName", value(context.taskName()));
        root.put("guideVersion", value(context.guideVersion()));
        root.put("documentId", value(context.documentId()));
        root.put("documentTitle", value(context.documentTitle()));
        root.put("exportedAt", value(context.exportedAt()));
        root.put("selection", value(context.content()));
        root.put("dataFormat", selection.label());
        root.put("diagramFormat", value(context.diagramFormat()));
        root.put("documentCount", documentIds(context).size());
        root.put("submissionCount", safeList(context.submissions()).size());
        root.put("fingerprintAlgorithm", "SHA-256");
        root.put("fingerprint", fingerprintOf(context));
        root.set("files", fileNames(context, selection));
        ArrayNode documents = root.putArray("documents");
        for (String documentId : documentIds(context)) {
            ObjectNode document = documents.addObject();
            document.put("documentId", documentId);
            if (!blank(context.documentTitle())) {
                document.put("title", context.documentTitle().trim());
            }
        }
        root.set("annotators", annotatorsArray(context));
        root.set("arbiter", arbiterNode(context));
        return pretty(root);
    }

    private ArrayNode fileNames(ExportPackageContext context, DataSelection selection) {
        ArrayNode files = OBJECT_MAPPER.createArrayNode();
        files.add("manifest.json");
        boolean includeData = wantsData(context.content());
        boolean includeDiagram = wantsDiagram(context.content());
        if (!includeData && !includeDiagram) {
            includeData = true;
            includeDiagram = true;
        }
        if (includeData && selection.includesExcel()) {
            files.add("annotations.xlsx");
            files.add("annotations.tsv");
        }
        if (includeData && selection.includesJson()) {
            files.add("annotations.json");
        }
        files.add("guide.json");
        if (includeDiagram) {
            files.add("diagrams/README.txt");
        }
        if (includeDiagram && (context.diagram() != null || (context.version() != null
                && !blank(context.version().diagramId())))) {
            String diagramId = context.diagram() != null && !blank(context.diagram().diagramId())
                    ? context.diagram().diagramId() : context.version().diagramId();
            files.add("diagrams/diagram-" + safeName(diagramId) + ".json");
            String format = diagramFormat(context.diagramFormat());
            files.add("diagrams/diagram-" + safeName(diagramId) + "." + format);
        }
        return files;
    }

    private String diagramFormat(String value) {
        return DiagramImageRenderer.extension(value);
    }

    private ObjectNode annotationsNode(ExportPackageContext context) {
        ObjectNode root = OBJECT_MAPPER.createObjectNode();
        FinalVersion version = context.version();
        root.put("formatVersion", FORMAT_VERSION);
        root.put("taskId", value(context.taskId()));
        root.put("taskName", value(context.taskName()));
        root.put("guideVersion", value(context.guideVersion()));
        root.put("documentId", value(context.documentId()));
        root.put("documentTitle", value(context.documentTitle()));
        root.put("exportedAt", value(context.exportedAt()));
        root.put("dataFormat", DataSelection.of(context.dataFormat()).label());
        root.put("fingerprint", fingerprintOf(context));
        ArrayNode documentIds = root.putArray("documentIds");
        for (String documentId : documentIds(context)) {
            documentIds.add(documentId);
        }
        root.set("annotators", annotatorsArray(context));
        root.set("arbiter", arbiterNode(context));
        root.set("submissions", submissionsArray(context));
        root.set("finalVersion", finalVersionNode(version));
        root.set("positions", positionsNode(context));
        root.set("tags", tagsNode(context));
        root.set("relations", relationsNode(context));
        root.set("nesting", nestingNode(context));
        root.set("diagram", diagramNode(context));
        return root;
    }

    private ObjectNode finalVersionNode(FinalVersion version) {
        ObjectNode detail = OBJECT_MAPPER.createObjectNode();
        if (version == null) {
            return detail;
        }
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
        detail.put("confirmedAt", time(version.confirmedAt()));
        detail.put("status", value(version.status()));
        return detail;
    }

    private ArrayNode submissionsArray(ExportPackageContext context) {
        ArrayNode submissions = OBJECT_MAPPER.createArrayNode();
        for (Submission submission : safeList(context.submissions())) {
            ObjectNode node = submissions.addObject();
            node.put("submissionId", value(submission.submissionId()));
            node.put("annotatorId", value(submission.annotatorId()));
            node.put("annotatorName", value(annotatorName(context, submission.annotatorId())));
            node.put("taskId", value(submission.taskId()));
            node.put("documentId", value(submission.documentId()));
            node.put("roundId", value(submission.roundId()));
            node.put("roundType", submission.round() == null ? "" : submission.round().name());
            node.put("guideVersion", value(submission.guideVersion()));
            node.put("submittedAt", time(submission.submittedAt()));
            node.put("status", submission.status() == null ? "" : submission.status().name());
            node.put("returnReason", value(submission.returnReason()));
            node.put("content", value(submission.content()));
        }
        return submissions;
    }

    private ObjectNode positionsNode(ExportPackageContext context) {
        ObjectNode positions = OBJECT_MAPPER.createObjectNode();
        FinalVersion version = context.version();
        CutVersion cut = context.cutVersion();
        positions.put("cutVersionId", value(version == null ? null : version.cutVersionId()));
        positions.put("elementVersionId", value(version == null ? null : version.elementVersionId()));
        positions.put("available", cut != null);
        if (cut != null) {
            positions.put("annotatorId", value(cut.annotatorId()));
            positions.put("roundId", value(cut.roundId()));
            positions.put("savedAt", time(cut.savedAt()));
            ArrayNode cutPoints = positions.putArray("cutPoints");
            for (String cutPoint : safeList(cut.cutPoints())) {
                cutPoints.add(value(cutPoint));
            }
            ArrayNode paragraphIds = positions.putArray("paragraphIds");
            for (String paragraphId : safeList(cut.paragraphIds())) {
                paragraphIds.add(value(paragraphId));
            }
        }
        ArrayNode elements = positions.putArray("elements");
        for (Element element : safeList(context.elements())) {
            ObjectNode node = elements.addObject();
            node.put("elementId", value(element.elementId()));
            node.put("cutVersionId", value(element.cutVersionId()));
            node.put("elementVersionId", value(element.versionId()));
            node.put("paragraph", value(element.paragraph()));
            node.put("typeCode", value(element.typeCode()));
            node.put("subtype", value(element.subtype()));
            node.put("label", elementLabel(element));
            node.put("sequence", element.sequence());
            node.put("startOffset", element.startOffset());
            node.put("endOffset", element.endOffset());
            node.put("proposition", element.proposition());
            node.put("content", value(element.content()));
            node.put("difficultQuestion", value(element.difficultQuestion()));
        }
        return positions;
    }

    private ObjectNode tagsNode(ExportPackageContext context) {
        ObjectNode tags = OBJECT_MAPPER.createObjectNode();
        FinalVersion version = context.version();
        tags.put("elementVersionId", value(version == null ? null : version.elementVersionId()));
        ArrayNode items = tags.putArray("items");
        for (Element element : safeList(context.elements())) {
            ObjectNode node = items.addObject();
            node.put("elementId", value(element.elementId()));
            node.put("typeCode", value(element.typeCode()));
            node.put("subtype", value(element.subtype()));
            node.put("label", elementLabel(element));
            node.put("proposition", element.proposition());
            node.put("sequence", element.sequence());
            node.put("content", value(element.content()));
        }
        return tags;
    }

    private ObjectNode relationsNode(ExportPackageContext context) {
        ObjectNode relations = OBJECT_MAPPER.createObjectNode();
        FinalVersion version = context.version();
        relations.put("relationVersionId", value(version == null ? null : version.relationVersionId()));
        ArrayNode items = relations.putArray("items");
        for (Relation relation : safeList(context.relations())) {
            items.add(relationNode(relation));
        }
        return relations;
    }

    private ObjectNode nestingNode(ExportPackageContext context) {
        ObjectNode nesting = OBJECT_MAPPER.createObjectNode();
        FinalVersion version = context.version();
        nesting.put("relationVersionId", value(version == null ? null : version.relationVersionId()));
        List<Relation> relations = new ArrayList<>(safeList(context.relations()));
        relations.sort(Comparator.comparingInt(Relation::nestingLevel));
        ArrayNode items = nesting.putArray("items");
        Set<Integer> levels = new LinkedHashSet<>();
        for (Relation relation : relations) {
            ObjectNode node = items.addObject();
            node.put("relationId", value(relation.relationId()));
            node.put("nestingLevel", relation.nestingLevel());
            node.put("formalExpression", value(relation.formalExpression()));
            ArrayNode elementIds = node.putArray("elementIds");
            for (String elementId : safeList(relation.elementIds())) {
                elementIds.add(value(elementId));
            }
            levels.add(relation.nestingLevel());
        }
        ArrayNode levelArray = nesting.putArray("levels");
        for (Integer level : levels) {
            levelArray.add(level);
        }
        nesting.put("maxNestingLevel", levels.stream().mapToInt(Integer::intValue).max().orElse(0));
        return nesting;
    }

    private ObjectNode diagramNode(ExportPackageContext context) {
        ObjectNode node = OBJECT_MAPPER.createObjectNode();
        Diagram diagram = context.diagram();
        String diagramId = diagram != null && !blank(diagram.diagramId())
                ? diagram.diagramId()
                : (context.version() == null ? null : context.version().diagramId());
        if (blank(diagramId)) {
            node.put("diagramId", "");
            node.put("available", false);
            return node;
        }
        node.put("diagramId", diagramId.trim());
        node.put("available", diagram != null);
        if (diagram == null) {
            node.put("message", "导出层仅保存图示标识，渲染文件请从标注界面重新导出");
            return node;
        }
        node.put("relationVersionId", value(diagram.relationVersionId()));
        node.put("layout", value(diagram.layout()));
        node.put("version", diagram.version());
        node.put("reviewStatus", value(diagram.reviewStatus()));
        node.put("createdBy", value(diagram.createdBy()));
        node.put("createdAt", time(diagram.createdAt()));
        ArrayNode nodes = node.putArray("nodes");
        for (String item : safeList(diagram.nodes())) {
            nodes.add(value(item));
        }
        ArrayNode edges = node.putArray("edges");
        for (String item : safeList(diagram.edges())) {
            edges.add(value(item));
        }
        return node;
    }

    private ObjectNode relationNode(Relation relation) {
        ObjectNode node = OBJECT_MAPPER.createObjectNode();
        node.put("relationId", value(relation.relationId()));
        node.put("elementVersionId", value(relation.elementVersionId()));
        node.put("relationNo", value(relation.relationNo()));
        node.put("type", value(relation.type()));
        node.put("direction", value(relation.direction()));
        node.put("formalExpression", value(relation.formalExpression()));
        node.put("nestingLevel", relation.nestingLevel());
        ArrayNode elementIds = node.putArray("elementIds");
        for (String elementId : safeList(relation.elementIds())) {
            elementIds.add(value(elementId));
        }
        return node;
    }

    private List<List<String>> table(ExportPackageContext context) {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("类型", "对象", "值"));
        if (context == null) {
            return rows;
        }
        appendRow(rows, "任务名称", "任务", context.taskName());
        appendRow(rows, "任务标识", "任务", context.taskId());
        appendRow(rows, "指南版本", "指南", context.guideVersion());
        for (String documentId : documentIds(context)) {
            appendRow(rows, "文书", firstNonBlank(context.documentTitle(), documentId), documentId);
        }
        for (Annotator annotator : safeList(context.annotators())) {
            if (annotator != null && !blank(annotator.id())) {
                appendRow(rows, "标注员", firstNonBlank(annotator.name(), annotator.id()), annotator.id());
            }
        }
        if (context.arbiter() != null && !blank(context.arbiter().id())) {
            appendRow(rows, "裁定员", firstNonBlank(context.arbiter().name(), context.arbiter().id()),
                    context.arbiter().id());
        }
        FinalVersion version = context.version();
        if (version != null) {
            appendRow(rows, "最终版本", "版本", version.finalVersionId());
            appendRow(rows, "文书标识", "文书", version.documentId());
            appendRow(rows, "切分", "字符位置", version.cutVersionId());
            appendRow(rows, "命题", "命题列表", version.elementVersionId());
            appendRow(rows, "标签", "标签层级", version.elementVersionId());
            appendRow(rows, "关系", "关系列表", version.relationVersionId());
            appendRow(rows, "图示", "图示结构", version.diagramId());
        }
        for (Submission submission : safeList(context.submissions())) {
            appendRow(rows, "提交", firstNonBlank(annotatorName(context, submission.annotatorId()),
                    submission.annotatorId(), submission.submissionId()), submission.submissionId());
            appendRow(rows, "提交时间", submission.submissionId(), time(submission.submittedAt()));
        }
        CutVersion cut = context.cutVersion();
        if (cut != null) {
            appendRow(rows, "切分版本", cut.versionId(), time(cut.savedAt()));
            for (String cutPoint : safeList(cut.cutPoints())) {
                appendRow(rows, "切分点", cut.versionId(), cutPoint);
            }
            for (String paragraphId : safeList(cut.paragraphIds())) {
                appendRow(rows, "段落", "段落标识", paragraphId);
            }
        }
        for (Element element : safeList(context.elements())) {
            appendRow(rows, "字符位置", element.elementId(),
                    element.startOffset() + "-" + element.endOffset());
            appendRow(rows, "标签", elementLabel(element), element.elementId());
            if (!blank(element.content())) {
                appendRow(rows, "命题内容", element.elementId(), element.content());
            }
        }
        for (Relation relation : safeList(context.relations())) {
            appendRow(rows, "关系定义", relation.relationId(),
                    firstNonBlank(relation.formalExpression(), relation.type(), relation.relationNo()));
            appendRow(rows, "嵌套", relation.relationId(), String.valueOf(relation.nestingLevel()));
            for (String elementId : safeList(relation.elementIds())) {
                appendRow(rows, "关系要素", relation.relationId(), elementId);
            }
        }
        Diagram diagram = context.diagram();
        if (diagram != null) {
            appendRow(rows, "论证图示", diagram.diagramId(), value(diagram.layout()));
            appendRow(rows, "图示节点数", diagram.diagramId(), String.valueOf(safeList(diagram.nodes()).size()));
            appendRow(rows, "图示边数", diagram.diagramId(), String.valueOf(safeList(diagram.edges()).size()));
        }
        return rows;
    }

    private ArrayNode annotatorsArray(ExportPackageContext context) {
        ArrayNode annotators = OBJECT_MAPPER.createArrayNode();
        for (Annotator annotator : safeList(context.annotators())) {
            if (annotator == null) {
                continue;
            }
            ObjectNode node = annotators.addObject();
            node.put("id", value(annotator.id()));
            node.put("name", value(annotator.name()));
        }
        return annotators;
    }

    private ObjectNode arbiterNode(ExportPackageContext context) {
        ObjectNode arbiter = OBJECT_MAPPER.createObjectNode();
        if (context.arbiter() != null) {
            arbiter.put("id", value(context.arbiter().id()));
            arbiter.put("name", value(context.arbiter().name()));
        } else {
            arbiter.put("id", "");
            arbiter.put("name", "");
        }
        return arbiter;
    }

    private String annotatorName(ExportPackageContext context, String annotatorId) {
        if (blank(annotatorId)) {
            return null;
        }
        String id = annotatorId.trim();
        if (context.arbiter() != null && id.equals(context.arbiter().id())) {
            return firstNonBlank(context.arbiter().name(), id);
        }
        for (Annotator annotator : safeList(context.annotators())) {
            if (annotator != null && id.equals(annotator.id())) {
                return firstNonBlank(annotator.name(), id);
            }
        }
        return null;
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
            root.set("diagramRules", OBJECT_MAPPER.valueToTree(guide.diagramRules()));
            root.set("nonPropositionTypes", OBJECT_MAPPER.valueToTree(guide.nonPropositionTypes()));
            root.set("propositionTypes", OBJECT_MAPPER.valueToTree(guide.propositionTypes()));
            root.set("relationTypes", OBJECT_MAPPER.valueToTree(guide.relationTypes()));
        }
        return pretty(root);
    }

    private String diagramsReadme(ExportPackageContext context) {
        StringBuilder builder = new StringBuilder();
        builder.append("本导出包中的图示目录\n");
        builder.append("====================\n\n");
        String diagramId = context.diagram() != null && !blank(context.diagram().diagramId())
                ? context.diagram().diagramId()
                : (context.version() == null ? null : context.version().diagramId());
        if (blank(diagramId)) {
            builder.append("该任务没有图示数据。\n");
        } else {
            builder.append("图示标识：").append(diagramId.trim()).append('\n');
            builder.append("图示详情（节点、边、布局）见 annotations.json（如导出数据格式包含 JSON）的 diagram 字段，")
                    .append("或本目录下 diagram-").append(safeName(diagramId)).append(".json。\n");
            builder.append("如需位图或 SVG 图片，请在标注界面重新生成图示后导出。\n");
        }
        return builder.toString();
    }

    private void writeEntry(ZipOutputStream zip, String name, String content) throws IOException {
        writeBytes(zip, name, content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8));
    }

    private void writeBytes(ZipOutputStream zip, String name, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content == null ? new byte[0] : content);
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
        if (!isOwnExportPackage(manifest)) {
            return new ImportPreview("", 0, 0, false,
                    List.of("不是本系统的导出包，请上传由本系统导出的 ZIP 文件"));
        }
        return parsePackage(manifest, manifestText, entries, currentGuideVersion);
    }

    /**
     * 判断 manifest 是否为本系统导出包：优先看 format 标记，
     * 兼容旧包（无 format）时检查本系统 manifest 必有的字段。
     * 这样普通的 ZIP、其他系统的 manifest 会得到“不是本系统的导出包”而不是笼统的解析失败。
     */
    private boolean isOwnExportPackage(JsonNode manifest) {
        String format = firstText(manifest, "format");
        if (!blank(format)) {
            return EXPORT_FORMAT.equalsIgnoreCase(format.trim());
        }
        for (String key : List.of("formatVersion", "taskId", "taskName", "guideVersion",
                "documentId", "documentCount", "submissionCount", "files", "annotators")) {
            if (manifest.has(key)) {
                return true;
            }
        }
        return false;
    }

    private ImportPreview parsePackage(
            JsonNode manifest,
            String manifestText,
            Map<String, byte[]> entries,
            String currentGuideVersion) {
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
        String fingerprint = fingerprintOf(manifest, manifestText);
        return new ImportPreview(taskName, documentCount, submissionCount, guideVersionMatch, errors,
                taskId, guideVersion, currentGuideVersion, documentId, documentTitle, documentIds,
                annotatorIds, annotatorNames, arbiterId, arbiterName, exportedAt, warnings, fingerprint);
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
            documentCount = countArray(root.path("documentIds"));
        }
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

    private void appendRow(List<List<String>> rows, String type, String object, String value) {
        // 公式注入防护：单元格以 = + - @ 起首时前置单引号，TSV 与 XLSX 使用同一口径。
        rows.add(List.of(safeCell(type), safeCell(object), safeCell(value)));
    }

    private String safeCell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@') {
            return "'" + value;
        }
        return value;
    }

    private String elementLabel(Element element) {
        if (element == null) {
            return "";
        }
        String typeCode = element.typeCode() == null ? "" : element.typeCode().trim();
        String subtype = element.subtype() == null ? "" : element.subtype().trim();
        if (typeCode.isEmpty()) {
            return subtype;
        }
        return subtype.isEmpty() ? typeCode : typeCode + "/" + subtype;
    }

    private List<String> documentIds(ExportPackageContext context) {
        Set<String> result = new LinkedHashSet<>();
        for (String documentId : safeList(context.documentIds())) {
            if (!blank(documentId)) {
                result.add(documentId.trim());
            }
        }
        if (!blank(context.documentId())) {
            result.add(context.documentId().trim());
        }
        if (context.version() != null && !blank(context.version().documentId())) {
            result.add(context.version().documentId().trim());
        }
        return new ArrayList<>(result);
    }

    private String fingerprintOf(ExportPackageContext context) {
        return sha256(String.join(FINGERPRINT_SEPARATOR,
                emptyIfNull(context.taskId()),
                emptyIfNull(context.taskName()),
                emptyIfNull(context.guideVersion()),
                emptyIfNull(context.documentId()),
                emptyIfNull(context.exportedAt())));
    }

    private String fingerprintOf(JsonNode manifest, String manifestText) {
        String core = String.join(FINGERPRINT_SEPARATOR,
                emptyIfNull(firstText(manifest, "taskId")),
                emptyIfNull(firstText(manifest, "taskName", "name")),
                emptyIfNull(firstText(manifest, "guideVersion", "guide")),
                emptyIfNull(firstText(manifest, "documentId")),
                emptyIfNull(firstText(manifest, "exportedAt")));
        if (core.replace(FINGERPRINT_SEPARATOR, "").isBlank()) {
            return sha256(emptyIfNull(manifestText));
        }
        return sha256(core);
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte item : hash) {
                hex.append(String.format("%02x", item));
            }
            return hex.toString();
        } catch (Exception exception) {
            return "";
        }
    }

    private String time(LocalDateTime value) {
        return value == null ? "" : value.format(TIME_FORMAT);
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private String emptyIfNull(String value) {
        return value == null ? "" : value;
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

    /**
     * 数据格式选择：Excel 只输出 Excel/TSV 表格，JSON 只输出 JSON，两者都输出。
     * 未填写时按“两者”处理，兼容旧客户端。
     */
    enum DataSelection {
        EXCEL("Excel", true, false),
        JSON("JSON", false, true),
        BOTH("Both", true, true);

        private final String label;
        private final boolean includesExcel;
        private final boolean includesJson;

        DataSelection(String label, boolean includesExcel, boolean includesJson) {
            this.label = label;
            this.includesExcel = includesExcel;
            this.includesJson = includesJson;
        }

        static DataSelection of(String dataFormat) {
            if (dataFormat == null || dataFormat.isBlank()) {
                return BOTH;
            }
            String value = dataFormat.trim().toLowerCase(Locale.ROOT);
            boolean both = value.contains("both") || value.contains("两者") || value.contains("全部")
                    || value.contains("all");
            boolean json = value.contains("json");
            boolean excel = value.contains("excel") || value.contains("xlsx") || value.contains("表格");
            if (both || (json && excel)) {
                return BOTH;
            }
            if (json) {
                return JSON;
            }
            if (excel) {
                return EXCEL;
            }
            return BOTH;
        }

        String label() {
            return label;
        }

        boolean includesExcel() {
            return includesExcel;
        }

        boolean includesJson() {
            return includesJson;
        }
    }
}
