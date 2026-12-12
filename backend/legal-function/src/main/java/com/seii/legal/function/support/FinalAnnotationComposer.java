package com.seii.legal.function.support;

import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.function.support.AnnotationPayloadAdapter.AnnotationContent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 最终标注数据生成器：以统一切分为骨架，按结构化裁定结果选择每段的标注，
 * 关系/图示按裁定选中的标注员整体采用，避免“裁定选了甲、最终却整份复制乙”。
 *
 * <p>这是最终版本的唯一生成入口；调用方只负责保存它产出的版本链。</p>
 */
@org.springframework.stereotype.Component
public final class FinalAnnotationComposer {

    private static final Set<String> TYPE_CODES = Set.of(
            "SF", "GF", "SM", "GM", "SM-C", "GM-L", "GM-I", "GM-U", "GM-M", "GM-O",
            "S", "J", "M", "I", "A");

    private final AnnotationPayloadAdapter adapter;

    public FinalAnnotationComposer(AnnotationPayloadAdapter adapter) {
        this.adapter = adapter;
    }

    public record Result(AnnotationVersionChainBuilder.Snapshot snapshot,
                         String baseAnnotatorId, String relationAnnotatorId,
                         List<Map<String, Object>> diagram) {
    }

    public Result compose(
            CutVersion unifiedCut,
            String documentText,
            List<Submission> submissions,
            List<AdjudicationRecord> decisions) {
        List<Submission> valid = submissions == null ? List.of() : submissions.stream()
                .filter(Objects::nonNull)
                .filter(submission -> submission.content() != null && !submission.content().isBlank())
                .toList();
        if (valid.isEmpty()) {
            return null;
        }
        Map<String, AnnotationContent> contents = new LinkedHashMap<>();
        for (Submission submission : valid) {
            try {
                contents.put(submission.annotatorId(), adapter.fromStorageJson(submission.content()));
            } catch (RuntimeException ignored) {
                // 损坏的提交不参与最终版本合成，由就绪检查的 blockers 暴露。
            }
        }
        if (contents.isEmpty()) {
            return null;
        }
        List<AdjudicationRecord> effective = decisions == null ? List.of() : decisions.stream()
                .filter(FinalAnnotationComposer::effective)
                .toList();
        String baseAnnotatorId = winner(effective, contents.keySet());
        if (baseAnnotatorId == null) {
            baseAnnotatorId = contents.keySet().iterator().next();
        }
        String relationAnnotatorId = winnerOfKind(effective, "RELATION", contents.keySet());
        if (relationAnnotatorId == null) {
            relationAnnotatorId = baseAnnotatorId;
        }

        List<Map<String, Object>> segments = segments(unifiedCut, documentText);
        List<Map<String, Object>> finalSegments = new ArrayList<>();
        for (Map<String, Object> segment : segments) {
            String id = string(segment.get("id"));
            int start = integer(segment.get("start"));
            int end = integer(segment.get("end"));
            Map<String, Object> label = elementDecisionLabel(effective, contents, baseAnnotatorId,
                    id, start, end, segment.get("text"));
            Map<String, Object> row = new LinkedHashMap<>(segment);
            row.put("type", string(label.get("type")));
            row.put("subtype", string(label.get("subtype")));
            row.put("difficultQuestion", string(label.get("difficultQuestion")));
            finalSegments.add(row);
        }

        AnnotationContent base = contents.getOrDefault(baseAnnotatorId, adapter.empty());
        AnnotationContent relationSource = contents.getOrDefault(relationAnnotatorId, base);
        // 图示结构由最终要素/关系生成；标注员提交的图示只用于复用节点坐标。
        List<Map<String, Object>> diagram = DiagramComposer.compose(
                finalSegments, relationSource.relations(), relationSource.diagram());
        AnnotationContent composed = new AnnotationContent(
                List.of(),
                finalSegments,
                relationSource.relations(),
                diagram);
        return new Result(
                AnnotationVersionChainBuilder.build(composed, adapter),
                baseAnnotatorId,
                relationAnnotatorId,
                diagram);
    }

    private Map<String, Object> elementDecisionLabel(
            List<AdjudicationRecord> decisions,
            Map<String, AnnotationContent> contents,
            String baseAnnotatorId,
            String paragraphId,
            int start,
            int end,
            Object text) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "");
        result.put("subtype", "");
        result.put("difficultQuestion", "");
        // 后裁定的结果覆盖先裁定，保证同一段只留最后一次明确选择。
        for (AdjudicationRecord decision : decisions) {
            String kind = kindOf(decision);
            if (!"ELEMENT".equals(kind)) {
                continue;
            }
            if (!overlaps(decision, start, end)) {
                continue;
            }
            String chosen = decision.selectedAnnotatorId();
            String payload = payloadOf(decision);
            Map<String, Object> label = chosen == null ? null
                    : labelFrom(contents.get(chosen), paragraphId, start, end, text);
            if (label != null && !string(label.get("type")).isBlank()) {
                result.putAll(label);
                continue;
            }
            if (isTypeCode(payload)) {
                result.put("type", payload);
                result.put("subtype", "");
            }
        }
        Map<String, Object> baseLabel = labelFrom(contents.get(baseAnnotatorId),
                paragraphId, start, end, text);
        if (baseLabel != null && string(result.get("type")).isBlank()) {
            result.putAll(baseLabel);
        }
        return result;
    }

    private static Map<String, Object> labelFrom(
            AnnotationContent content, String paragraphId, int start, int end, Object text) {
        if (content == null || content.segments() == null) {
            return null;
        }
        Map<String, Object> exact = null;
        Map<String, Object> containing = null;
        for (Map<String, Object> row : content.segments()) {
            if (row == null) {
                continue;
            }
            String id = string(row.get("id"));
            int rowStart = integer(row.get("start"));
            int rowEnd = integer(row.get("end"));
            if (!paragraphId.isBlank() && paragraphId.equals(id)) {
                exact = row;
                break;
            }
            if (rowStart == start && rowEnd == end) {
                exact = row;
            } else if (rowStart <= start && rowEnd >= end) {
                containing = row;
            }
        }
        Map<String, Object> row = exact != null ? exact : containing;
        if (row == null) {
            return null;
        }
        Map<String, Object> label = new LinkedHashMap<>();
        label.put("type", string(row.get("type")));
        label.put("subtype", string(row.get("subtype")));
        label.put("difficultQuestion", string(row.get("difficultQuestion")));
        return label;
    }

    private static List<Map<String, Object>> segments(CutVersion cut, String text) {
        List<Map<String, Object>> segments = new ArrayList<>();
        if (cut == null || cut.cutPoints() == null || cut.cutPoints().isEmpty()
                || text == null || text.isBlank()) {
            return segments;
        }
        List<String> ids = cut.paragraphIds() == null ? List.of() : cut.paragraphIds();
        int start = 0;
        for (int index = 0; index < cut.cutPoints().size(); index++) {
            int end = offset(cut.cutPoints().get(index), text.length());
            if (end <= start) {
                continue;
            }
            String id = index < ids.size() && !ids.get(index).isBlank()
                    ? ids.get(index) : "P" + (segments.size() + 1);
            segments.add(segment(id, text.substring(start, end), start, end));
            start = end;
        }
        if (start < text.length()) {
            String id = ids.size() > segments.size() && !ids.get(segments.size()).isBlank()
                    ? ids.get(segments.size()) : "P" + (segments.size() + 1);
            segments.add(segment(id, text.substring(start), start, text.length()));
        }
        return segments;
    }

    private static Map<String, Object> segment(String id, String text, int start, int end) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("text", text);
        row.put("start", start);
        row.put("end", end);
        row.put("type", "");
        row.put("subtype", "");
        return row;
    }

    private static String winner(List<AdjudicationRecord> decisions, Set<String> annotators) {
        Map<String, Integer> votes = new LinkedHashMap<>();
        for (AdjudicationRecord decision : decisions) {
            String selected = decision.selectedAnnotatorId();
            if (selected != null && annotators.contains(selected)) {
                votes.merge(selected, 1, Integer::sum);
            }
        }
        return votes.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private static String winnerOfKind(List<AdjudicationRecord> decisions, String kind,
                                       Set<String> annotators) {
        return winner(decisions.stream().filter(item -> kind.equals(kindOf(item))).toList(),
                annotators);
    }

    private static boolean overlaps(AdjudicationRecord decision, int start, int end) {
        Integer targetStart = decision.targetStart();
        Integer targetEnd = decision.targetEnd();
        if (targetStart == null || targetEnd == null) {
            return false;
        }
        return targetStart < end && targetEnd > start;
    }

    private static String kindOf(AdjudicationRecord decision) {
        if (decision.conflictKind() != null && !decision.conflictKind().isBlank()) {
            return decision.conflictKind().trim().toUpperCase();
        }
        if (decision.conflictId() != null && decision.conflictId().startsWith("r-")) {
            return "RELATION";
        }
        return "ELEMENT";
    }

    private static String payloadOf(AdjudicationRecord decision) {
        if (decision.selectedPayload() != null && !decision.selectedPayload().isBlank()) {
            return decision.selectedPayload().trim();
        }
        return decision.result() == null ? "" : decision.result().trim();
    }

    private static boolean effective(AdjudicationRecord decision) {
        if (decision == null || decision.result() == null || decision.result().isBlank()) {
            return false;
        }
        String method = decision.method() == null ? "" : decision.method();
        return !method.contains("专家") && !decision.result().contains("专家");
    }

    private static boolean isTypeCode(String value) {
        if (value == null) {
            return false;
        }
        String text = value.trim();
        return TYPE_CODES.contains(text) && text.length() <= 6;
    }

    private static int offset(String value, int max) {
        String raw = value == null ? "" : value.contains(":") ? value.substring(value.indexOf(':') + 1) : value;
        try {
            return Math.max(0, Math.min(max, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException ignored) {
            return max;
        }
    }

    private static int integer(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? 0 : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
