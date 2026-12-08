package com.seii.legal.rule.interval;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 把标注提交中的 {@code segments} 与 {@code pieces} 规范化为规则层的 {@link IntervalElement}。
 *
 * <p>数据口径：真正的标签选择差异在 {@code pieces.type}，{@code segments.type} 可能与之不一致。
 * 因此同一个 id 的 piece 与 segment 会合并成一个 element：</p>
 * <ol>
 *   <li>标签类型以 {@code pieces.type} 为准；</li>
 *   <li>piece 自带 start/end 时直接使用；</li>
 *   <li>否则用同 id 的 segment 提供 start/end；</li>
 *   <li>没有同 id segment 时，按 piece.text 在原文中单调 cursor 推导；</li>
 *   <li>只有完全没有对应 piece 的区间才回退使用 segment 的 type 与 offset；</li>
 *   <li>同一 id 的 piece 与 segment 不会被计成两个 element。</li>
 * </ol>
 */
public final class IntervalElementBuilder {

    private IntervalElementBuilder() {
    }

    /**
     * @param segments     段落行，通常带有 start/end/text/type
     * @param pieces       标注块行，通常只有 id/text/type，没有 offset
     * @param documentText 原文
     * @return 按 start 升序排列的区间元素，无法定位的行会被丢弃
     */
    public static List<IntervalElement> build(
            List<Map<String, Object>> segments,
            List<Map<String, Object>> pieces,
            String documentText) {
        String document = documentText == null ? "" : documentText;
        List<Row> segmentRows = rows(segments);
        Map<String, Row> segmentsById = new LinkedHashMap<>();
        for (Row row : segmentRows) {
            if (!row.id().isBlank()) {
                segmentsById.putIfAbsent(row.id(), row);
            }
        }

        Set<Row> consumed = Collections.newSetFromMap(new IdentityHashMap<>());
        List<IntervalElement> elements = new ArrayList<>();
        int cursor = 0;

        for (Row piece : rows(pieces)) {
            Row segment = matchSegment(piece, segmentRows, segmentsById, consumed);
            Resolved resolved = resolve(piece, segment, document, cursor);
            if (resolved == null) {
                continue;
            }
            if (segment != null) {
                consumed.add(segment);
            }
            cursor = Math.max(cursor, resolved.end());
            elements.add(new IntervalElement(resolved.start(), resolved.end(), resolved.text(), resolved.type()));
        }

        // 没有对应 piece 的区间才回退到 segment 自身的 type/offset
        for (Row segment : segmentRows) {
            if (consumed.contains(segment)) {
                continue;
            }
            Resolved resolved = resolve(null, segment, document, cursor);
            if (resolved == null) {
                continue;
            }
            cursor = Math.max(cursor, resolved.end());
            elements.add(new IntervalElement(resolved.start(), resolved.end(), resolved.text(), resolved.type()));
        }

        elements.sort(Comparator
                .comparingInt(IntervalElement::start)
                .thenComparingInt(IntervalElement::end));
        return elements;
    }

    private static Row matchSegment(
            Row piece, List<Row> segmentRows, Map<String, Row> segmentsById, Set<Row> consumed) {
        if (!piece.id().isBlank()) {
            Row byId = segmentsById.get(piece.id());
            if (byId != null && !consumed.contains(byId)) {
                return byId;
            }
        }
        // id 对不上时退回按文本配对，避免同一区间被 piece/segment 重复计算
        if (!piece.text().isBlank()) {
            for (Row candidate : segmentRows) {
                if (!consumed.contains(candidate) && piece.text().equals(candidate.text())) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private static Resolved resolve(Row primary, Row fallback, String document, int cursor) {
        Integer start = primary == null ? null : primary.start();
        Integer end = primary == null ? null : primary.end();
        if (!isValidRange(start, end, document.length()) && fallback != null) {
            start = fallback.start();
            end = fallback.end();
        }
        String text = primary != null && !primary.text().isBlank()
                ? primary.text()
                : (fallback != null ? fallback.text() : "");
        String type = primary != null && !primary.type().isBlank()
                ? primary.type()
                : (fallback != null ? fallback.type() : "");

        if (!isValidRange(start, end, document.length())) {
            if (document.isEmpty() || text.isBlank()) {
                return null;
            }
            String needle = text.strip();
            int index = document.indexOf(needle, cursor);
            if (index < 0 && !needle.equals(text)) {
                index = document.indexOf(text, cursor);
                needle = text;
            }
            if (index < 0) {
                return null;
            }
            start = index;
            end = index + needle.length();
            text = needle;
        } else if (text.isBlank()) {
            text = document.substring(start, end);
        }
        return new Resolved(start, end, text, type);
    }

    private static boolean isValidRange(Integer start, Integer end, int documentLength) {
        return start != null && end != null
                && start >= 0 && end > start && end <= documentLength;
    }

    private static List<Row> rows(List<Map<String, Object>> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<Row> result = new ArrayList<>(rows.size());
        int index = 0;
        for (Map<String, Object> row : rows) {
            index++;
            if (row == null) {
                continue;
            }
            result.add(new Row(
                    stringOf(row.get("id")),
                    intOf(row.get("start")),
                    intOf(row.get("end")),
                    stringOf(row.get("text")),
                    stringOf(row.get("type"))));
        }
        return result;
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

    private record Row(String id, Integer start, Integer end, String text, String type) {
    }

    private record Resolved(int start, int end, String text, String type) {
    }
}
