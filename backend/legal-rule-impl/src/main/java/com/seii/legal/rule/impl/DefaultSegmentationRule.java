package com.seii.legal.rule.impl;

import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.DiffItem;
import com.seii.legal.rule.annotation.SegmentationRule;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

@Component
public class DefaultSegmentationRule implements SegmentationRule {

    private static final String[] TRANSITIONS = {
            "综上所述", "由此可见", "总而言之", "换句话说", "也就是说", "不仅如此", "与此同时",
            "因此", "所以", "但是", "然而", "不过", "而且", "并且", "此外", "同时",
            "鉴于", "由于", "因而", "从而", "总之", "据此", "对此", "另外",
            "首先", "其次", "最后", "综上", "相反", "反之", "例如", "比如", "其中"
    };

    public DefaultSegmentationRule() {
    }

    @Override
    public List<Integer> cutPoints(String text, String guideVersion) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        boolean[] marks = new boolean[text.length() + 1];
        boolean inQuote = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '“' || c == '「') {
                if (!inQuote) {
                    inQuote = true;
                    if (i > 0 && !Character.isWhitespace(text.charAt(i - 1))) {
                        marks[i] = true;
                    }
                }
                continue;
            }
            if (c == '”' || c == '」') {
                if (inQuote) {
                    inQuote = false;
                    marks[i + 1] = true;
                }
                continue;
            }
            if (c == '"') {
                if (inQuote) {
                    inQuote = false;
                    marks[i + 1] = true;
                } else {
                    inQuote = true;
                    if (i > 0 && !Character.isWhitespace(text.charAt(i - 1))) {
                        marks[i] = true;
                    }
                }
                continue;
            }
            if (inQuote) {
                continue;
            }
            if (c == '。' || c == '；' || c == ';' || c == '，' || c == ',') {
                marks[i + 1] = true;
                continue;
            }
            if (i > 0 && !isBoundary(text.charAt(i - 1))) {
                for (String word : TRANSITIONS) {
                    if (text.startsWith(word, i)) {
                        marks[i] = true;
                        break;
                    }
                }
            }
        }
        return normalizeMarks(text, marks);
    }

    @Override
    public List<String> numberParagraphs(List<Integer> cutPoints, String text) {
        List<String> labels = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return labels;
        }
        int index = 1;
        int previous = 0;
        for (int point : normalizePoints(cutPoints, text.length())) {
            if (point <= previous) {
                continue;
            }
            if (!text.substring(previous, point).isBlank()) {
                labels.add("P" + index);
                index++;
                previous = point;
            }
        }
        if (previous < text.length() && !text.substring(previous).isBlank()) {
            labels.add("P" + index);
        }
        return labels;
    }

    @Override
    public List<Integer> renumber(List<Integer> cutPoints, CutOperation operation) {
        List<Integer> points = normalizePoints(cutPoints, Integer.MAX_VALUE);
        if (operation != CutOperation.MERGE) {
            return points;
        }
        List<Integer> merged = new ArrayList<>();
        for (int point : points) {
            if (merged.isEmpty() || point - merged.get(merged.size() - 1) > 1) {
                merged.add(point);
            }
        }
        return merged;
    }

    @Override
    public List<Integer> findUncut(List<Integer> cutPoints, String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        Set<Integer> existing = new HashSet<>(normalizePoints(cutPoints, text.length()));
        Set<Integer> missing = new TreeSet<>();
        boolean inQuote = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '“' || c == '「') {
                inQuote = true;
                continue;
            }
            if (c == '”' || c == '」') {
                inQuote = false;
                continue;
            }
            if (c == '"') {
                inQuote = !inQuote;
                continue;
            }
            if (inQuote) {
                continue;
            }
            if ((c == '。' || c == '；' || c == ';') && i + 1 < text.length() && !existing.contains(i + 1)) {
                missing.add(i + 1);
            }
        }
        return new ArrayList<>(missing);
    }

    @Override
    public Agreement compareCut(List<Integer> cutA, List<Integer> cutB) {
        Set<Integer> a = new HashSet<>(normalizePoints(cutA, Integer.MAX_VALUE));
        Set<Integer> b = new HashSet<>(normalizePoints(cutB, Integer.MAX_VALUE));
        int total = a.size() + b.size();
        int matched = 0;
        for (int point : a) {
            if (b.contains(point)) {
                matched++;
            }
        }
        double agreement = total == 0 ? 0.0 : (2.0 * matched) / total;
        double difference = 1.0 - agreement;
        List<DiffItem> items = new ArrayList<>();
        if (total == 0) {
            items.add(new DiffItem("无数据", "切分点", "", "", "两人都没有切分结果"));
            return new Agreement(agreement, difference, items);
        }
        for (int point : new TreeSet<>(a)) {
            if (!b.contains(point)) {
                items.add(new DiffItem("标注边界", "切分点", String.valueOf(point), "", "仅甲切分"));
            }
        }
        for (int point : new TreeSet<>(b)) {
            if (!a.contains(point)) {
                items.add(new DiffItem("标注边界", "切分点", "", String.valueOf(point), "仅乙切分"));
            }
        }
        return new Agreement(agreement, difference, items);
    }

    private List<Integer> normalizeMarks(String text, boolean[] marks) {
        List<Integer> result = new ArrayList<>();
        int previous = 0;
        for (int i = 1; i < text.length(); i++) {
            if (!marks[i] || i <= previous) {
                continue;
            }
            if (text.substring(previous, i).isBlank()) {
                continue;
            }
            result.add(i);
            previous = i;
        }
        return result;
    }

    private List<Integer> normalizePoints(List<Integer> cutPoints, int maximum) {
        List<Integer> points = new ArrayList<>();
        if (cutPoints == null) {
            return points;
        }
        for (Integer point : cutPoints) {
            if (point != null) {
                points.add(point);
            }
        }
        points.removeIf(point -> point <= 0 || point > maximum);
        points.sort(Integer::compareTo);
        List<Integer> result = new ArrayList<>();
        for (int point : points) {
            if (result.isEmpty() || result.get(result.size() - 1) != point) {
                result.add(point);
            }
        }
        return result;
    }

    private boolean isBoundary(char c) {
        return c == '。' || c == '；' || c == ';' || c == '，' || c == ','
                || Character.isWhitespace(c) || c == '“' || c == '”'
                || c == '「' || c == '」' || c == '"';
    }
}
