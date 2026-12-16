package com.seii.legal.function.dto.adjudication;

import java.util.List;

/**
 * 区间多人比对结果：所有人一次展示在同一张表里。
 *
 * <p>{@code agreement}/{@code difference} 为按区间字符长度加权的平均两两一致度/差异度，
 * 取值范围 0-100；关系差异行不参与该加权。</p>
 *
 * <p>{@code relationConflicts} 为关系差异行数量；{@code warnings} 用于提示提交内容无法
 * 与原文对齐等数据不完整问题，正常时为空数组。</p>
 */
public record IntervalConflictList(
        List<AnnotatorSummary> annotators,
        double agreement,
        double difference,
        String documentText,
        List<IntervalConflict> conflicts,
        int relationConflicts,
        List<String> warnings,
        List<PairAgreement> pairAgreements,
        double maxAgreement,
        double averageAgreement,
        boolean allPairsAboveEighty,
        List<AnnotatorSegment> annotatorSegments,
        boolean hasSubmissions,
        boolean roundSubmitted
) {
    public IntervalConflictList(
            List<AnnotatorSummary> annotators,
            double agreement,
            double difference,
            String documentText,
            List<IntervalConflict> conflicts,
            int relationConflicts,
            List<String> warnings) {
        this(annotators, agreement, difference, documentText, conflicts, relationConflicts,
                warnings, List.of(), agreement, agreement, false, List.of(), true, false);
    }

    public IntervalConflictList(
            List<AnnotatorSummary> annotators,
            double agreement,
            double difference,
            String documentText,
            List<IntervalConflict> conflicts,
            int relationConflicts,
            List<String> warnings,
            List<PairAgreement> pairAgreements,
            double maxAgreement,
            double averageAgreement,
            boolean allPairsAboveEighty) {
        this(annotators, agreement, difference, documentText, conflicts, relationConflicts,
                warnings, pairAgreements, maxAgreement, averageAgreement, allPairsAboveEighty,
                List.of(), true, false);
    }

    public IntervalConflictList(
            List<AnnotatorSummary> annotators,
            double agreement,
            double difference,
            String documentText,
            List<IntervalConflict> conflicts,
            int relationConflicts,
            List<String> warnings,
            List<PairAgreement> pairAgreements,
            double maxAgreement,
            double averageAgreement,
            boolean allPairsAboveEighty,
            List<AnnotatorSegment> annotatorSegments) {
        this(annotators, agreement, difference, documentText, conflicts, relationConflicts,
                warnings, pairAgreements, maxAgreement, averageAgreement, allPairsAboveEighty,
                annotatorSegments, true, false);
    }
}
