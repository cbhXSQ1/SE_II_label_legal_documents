package com.seii.legal.function.support;

import com.seii.legal.function.support.AnnotationPayloadAdapter.AnnotationContent;
import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalElement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把标注提交中的 segments/pieces 规范化为规则层需要的区间元素。
 *
 * <p>同一个 id 的 segments 与 pieces 会合并：位置取 segments，标签类型与文本优先取 pieces。
 * 缺少 start/end 时按文本在原文中顺序查找；缺少 text 时用原文切片回填；找不到的文本不会
 * 伪造位置。</p>
 */
public final class IntervalAnnotationExtractor {

    /** 区间比对行统一使用的差异类型。 */
    public static final String DIFFERENCE_TYPE = "区间标注";

    private IntervalAnnotationExtractor() {
    }

    /** 提取结果：规范化后的 annotation、按 id 索引的元素、原始 content 是否含 segment/piece。 */
    public record Extraction(
            IntervalAnnotation annotation,
            Map<String, IntervalElement> elementsById,
            boolean hasRawRows
    ) {
    }

    public static IntervalAnnotation extract(
            String annotatorId, String annotatorName, AnnotationContent content, String documentText) {
        return analyze(annotatorId, annotatorName, content, documentText).annotation();
    }

    public static Extraction analyze(
            String annotatorId, String annotatorName, AnnotationContent content, String documentText) {
        String text = documentText == null ? "" : documentText;
        Map<String, MutableElement> merged = new LinkedHashMap<>();
        appendRows(merged, content == null ? null : content.segments());
        appendRows(merged, content == null ? null : content.pieces());

        List<IntervalElement> elements = new ArrayList<>();
        Map<String, IntervalElement> elementsById = new LinkedHashMap<>();
        int cursor = 0;
        for (Map.Entry<String, MutableElement> entry : merged.entrySet()) {
            MutableElement value = entry.getValue();
            Integer start = value.start;
            Integer end = value.end;
            String elementText = value.text == null ? "" : value.text;
            if ((start == null || end == null) && !elementText.isBlank()) {
                if (text.isEmpty()) {
                    continue;
                }
                int found = text.indexOf(elementText, cursor);
                if (found < 0) {
                    continue;
                }
                start = found;
                end = found + elementText.length();
                cursor = end;
            }
            if (start == null || end == null) {
                continue;
            }
            start = Math.max(0, start);
            end = Math.min(text.length(), end);
            if (end <= start) {
                continue;
            }
            if (elementText.isBlank()) {
                elementText = text.substring(start, end);
            }
            IntervalElement element = new IntervalElement(start, end, elementText, value.type);
            elements.add(element);
            elementsById.put(entry.getKey(), element);
        }
        AnnotationContent effective = content == null
                ? new AnnotationContent(List.of(), List.of(), List.of(), List.of()) : content;
        boolean hasRawRows = (effective.segments() != null && !effective.segments().isEmpty())
                || (effective.pieces() != null && !effective.pieces().isEmpty());
        return new Extraction(
                new IntervalAnnotation(annotatorId, annotatorName, elements),
                Map.copyOf(elementsById),
                hasRawRows);
    }

    private static void appendRows(Map<String, MutableElement> target, List<Map<String, Object>> rows) {
        if (rows == null) {
            return;
        }
        int index = 0;
        for (Map<String, Object> row : rows) {
            index++;
            if (row == null) {
                continue;
            }
            Integer start = intOf(row.get("start"));
            Integer end = intOf(row.get("end"));
            String text = stringOf(row.get("text"));
            String type = stringOf(row.get("type"));
            String id = stringOf(row.get("id"));
            if (id.isBlank()) {
                if (start != null && end != null) {
                    id = "@" + start + ":" + end;
                } else if (!text.isBlank()) {
                    id = "text:" + text;
                } else {
                    id = "row:" + index;
                }
            }
            MutableElement element = target.computeIfAbsent(id, key -> new MutableElement());
            if (element.start == null && start != null) {
                element.start = start;
            }
            if (element.end == null && end != null) {
                element.end = end;
            }
            if (!text.isBlank()) {
                // pieces 在 segments 之后处理：元素自身的文本与标签优先于段落。
                element.text = text;
            }
            if (!type.isBlank()) {
                element.type = type;
            }
        }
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

    private static final class MutableElement {
        private Integer start;
        private Integer end;
        private String text = "";
        private String type = "";
    }
}
