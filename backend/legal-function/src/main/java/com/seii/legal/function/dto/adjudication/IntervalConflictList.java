package com.seii.legal.function.dto.adjudication;

import java.util.List;

/**
 * 区间多人比对结果：所有人一次展示在同一张表里。
 *
 * <p>{@code agreement}/{@code difference} 为按区间字符长度加权的平均两两一致度/差异度，
 * 取值范围 0-100。</p>
 */
public record IntervalConflictList(
        List<AnnotatorSummary> annotators,
        double agreement,
        double difference,
        String documentText,
        List<IntervalConflict> conflicts
) {
}
