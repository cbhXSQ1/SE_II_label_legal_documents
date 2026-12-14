package com.seii.legal.rule.impl;

import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalBlock;
import com.seii.legal.rule.interval.IntervalCell;
import com.seii.legal.rule.interval.IntervalElement;
import com.seii.legal.rule.interval.IntervalPairAgreement;
import com.seii.legal.rule.interval.IntervalResult;
import com.seii.legal.rule.interval.IntervalRule;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/**
 * 按原文区间 start:end 对齐多个标注员结果的纯算法实现。
 *
 * <p>算法先把每个标注员的 element 补全为合法的 [start, end) 区间，再以所有端点切出原子区间，
 * 逐个原子区间判断覆盖情况、type 以及 element 边界是否一致（切分不同也算差异），最后按区间长度
 * 加权计算一致度。</p>
 */
@Component
public class DefaultIntervalRule implements IntervalRule {

    private static final double FULL = 100.0;

    @Override
    public IntervalResult analyze(List<IntervalAnnotation> annotations, String documentText) {
        String document = documentText == null ? "" : documentText;
        List<IntervalAnnotation> annotators = annotations == null ? List.of() : annotations;

        if (document.isEmpty() || annotators.isEmpty() || annotators.size() < 2) {
            return emptyResult();
        }

        // 1. 补全每个标注员的 element
        List<ResolvedAnnotator> resolved = new ArrayList<>(annotators.size());
        int validElements = 0;
        for (IntervalAnnotation annotation : annotators) {
            String annotatorId = annotation == null ? null : annotation.annotatorId();
            String annotatorName = annotation == null ? null : annotation.annotatorName();
            List<ResolvedElement> elements = annotation == null
                    ? List.of()
                    : resolve(annotation.elements(), document);
            validElements += elements.size();
            resolved.add(new ResolvedAnnotator(annotatorId, annotatorName, elements));
        }
        if (validElements == 0) {
            return emptyResult();
        }

        // 2. 端点切出原子区间
        Set<Integer> pointSet = new TreeSet<>();
        pointSet.add(0);
        pointSet.add(document.length());
        for (ResolvedAnnotator annotator : resolved) {
            for (ResolvedElement element : annotator.elements()) {
                pointSet.add(element.start());
                pointSet.add(element.end());
            }
        }
        List<Integer> points = new ArrayList<>(pointSet);
        List<int[]> atoms = new ArrayList<>();
        for (int i = 0; i + 1 < points.size(); i++) {
            int start = points.get(i);
            int end = points.get(i + 1);
            if (end > start) {
                atoms.add(new int[] {start, end});
            }
        }
        if (atoms.isEmpty()) {
            return emptyResult();
        }

        // 3. 逐原子区间计算覆盖、差异与两两匹配
        int pairTotal = resolved.size() * (resolved.size() - 1) / 2;
        long weightedLength = 0L;
        double weightedMatch = 0.0;
        double[] pairMatchedLength = new double[pairTotal];
        int[][] pairIndex = new int[resolved.size()][resolved.size()];
        int pairCursor = 0;
        for (int left = 0; left < resolved.size(); left++) {
            for (int right = left + 1; right < resolved.size(); right++) {
                pairIndex[left][right] = pairCursor++;
            }
        }
        List<IntervalBlock> blocks = new ArrayList<>();
        Set<String> emitted = new HashSet<>();

        for (int[] atom : atoms) {
            int start = atom[0];
            int end = atom[1];
            int length = end - start;

            List<IntervalCell> cells = new ArrayList<>(resolved.size());
            List<ResolvedElement> coveringElements = new ArrayList<>(resolved.size());
            Set<String> types = new HashSet<>();
            boolean anyMissing = false;
            boolean boundaryMismatch = false;
            for (ResolvedAnnotator annotator : resolved) {
                ResolvedElement covering = findCovering(annotator.elements(), start, end);
                coveringElements.add(covering);
                if (covering == null) {
                    anyMissing = true;
                    types.add(normalizeType(null));
                    cells.add(new IntervalCell(
                            annotator.annotatorId(), annotator.annotatorName(), null, false, null, null));
                } else {
                    types.add(normalizeType(covering.type()));
                    // 覆盖该原子区间的 element 起点/终点与原子区间不一致 => 切分不同
                    if (covering.start() != start || covering.end() != end) {
                        boundaryMismatch = true;
                    }
                    cells.add(new IntervalCell(annotator.annotatorId(), annotator.annotatorName(),
                            covering.type(), true, covering.start(), covering.end()));
                }
            }

            // 两两匹配：两人都覆盖、type 相同、且 element 起止完全相同
            int matches = 0;
            for (int i = 0; i < coveringElements.size(); i++) {
                ResolvedElement left = coveringElements.get(i);
                if (left == null) {
                    continue;
                }
                for (int j = i + 1; j < coveringElements.size(); j++) {
                    ResolvedElement right = coveringElements.get(j);
                    if (right != null
                            && normalizeType(left.type()).equals(normalizeType(right.type()))
                            && left.start() == right.start()
                            && left.end() == right.end()) {
                        matches++;
                        pairMatchedLength[pairIndex[i][j]] += length;
                    }
                }
            }
            double ratio = pairTotal == 0 ? 0.0 : (double) matches / pairTotal;
            weightedLength += length;
            weightedMatch += length * ratio;

            boolean inconsistentTypes = types.size() > 1;
            if (anyMissing || inconsistentTypes || boundaryMismatch) {
                String key = start + ":" + end;
                if (emitted.add(key)) {
                    blocks.add(new IntervalBlock(start, end, document.substring(start, end), List.copyOf(cells)));
                }
            }
        }

        if (weightedLength == 0L || pairTotal == 0) {
            return emptyResult();
        }
        double agreement = FULL * weightedMatch / weightedLength;
        double difference = FULL - agreement;
        List<IntervalPairAgreement> pairs = new ArrayList<>(pairTotal);
        for (int left = 0; left < resolved.size(); left++) {
            for (int right = left + 1; right < resolved.size(); right++) {
                double pairAgreement = FULL * pairMatchedLength[pairIndex[left][right]] / weightedLength;
                pairs.add(new IntervalPairAgreement(
                        resolved.get(left).annotatorId(), resolved.get(right).annotatorId(),
                        pairAgreement));
            }
        }
        return new IntervalResult(agreement, difference, List.copyOf(blocks), List.copyOf(pairs));
    }

    /**
     * 补全单个标注员的 element：偏移与文本互相回填，无法定位的 element 丢弃。
     *
     * <p>纯文本定位使用单调向后的 cursor，保证重复文本依次指向后面出现的位置。</p>
     */
    private List<ResolvedElement> resolve(List<IntervalElement> elements, String document) {
        if (elements == null || elements.isEmpty()) {
            return List.of();
        }
        List<ResolvedElement> resolved = new ArrayList<>(elements.size());
        int cursor = 0;
        for (IntervalElement element : elements) {
            if (element == null) {
                continue;
            }
            Integer start = element.start();
            Integer end = element.end();
            String text = element.text();

            if (isValidRange(start, end, document.length())) {
                String resolvedText = (text == null || text.isBlank())
                        ? document.substring(start, end)
                        : text;
                resolved.add(new ResolvedElement(start, end, resolvedText, element.type()));
                cursor = Math.max(cursor, end);
                continue;
            }

            // 偏移非法或缺失：尝试用 text 在文档中推导
            if (text == null) {
                continue;
            }
            String needle = text.strip();
            if (needle.isEmpty()) {
                continue;
            }
            int index = document.indexOf(needle, cursor);
            if (index < 0 && !needle.equals(text)) {
                index = document.indexOf(text, cursor);
                needle = text;
            }
            if (index < 0) {
                continue;
            }
            resolved.add(new ResolvedElement(index, index + needle.length(), needle, element.type()));
            cursor = index + needle.length();
        }
        return resolved;
    }

    private static boolean isValidRange(Integer start, Integer end, int documentLength) {
        return start != null && end != null
                && start >= 0 && end > start && end <= documentLength;
    }

    /**
     * 找覆盖整个 [start, end) 的 element；多个时取跨度最小的，跨度相同取标注顺序靠前的。
     */
    private static ResolvedElement findCovering(List<ResolvedElement> elements, int start, int end) {
        ResolvedElement best = null;
        int bestSpan = Integer.MAX_VALUE;
        for (ResolvedElement element : elements) {
            if (element.start() <= start && element.end() >= end) {
                int span = element.end() - element.start();
                if (span < bestSpan) {
                    bestSpan = span;
                    best = element;
                }
            }
        }
        return best;
    }

    private static String normalizeType(String type) {
        return type == null ? "" : type;
    }

    private static IntervalResult emptyResult() {
        return new IntervalResult(0.0, 0.0, List.of());
    }

    private record ResolvedElement(int start, int end, String text, String type) {
    }

    private record ResolvedAnnotator(String annotatorId, String annotatorName, List<ResolvedElement> elements) {
        private ResolvedAnnotator {
            Objects.requireNonNull(elements);
        }
    }
}
