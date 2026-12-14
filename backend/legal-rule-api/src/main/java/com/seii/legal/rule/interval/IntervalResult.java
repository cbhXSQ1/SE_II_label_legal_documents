package com.seii.legal.rule.interval;

import java.util.List;

/**
 * 区间比对结果。
 *
 * <p>{@code pairs} 与 {@code agreement} 来自同一次原子区间计算：前者是逐对一致度，
 * 后者是按区间长度加权的整体一致度。门禁与页面展示都应只使用这里的结果。</p>
 */
public record IntervalResult(
        double agreement,
        double difference,
        List<IntervalBlock> blocks,
        List<IntervalPairAgreement> pairs
) {
    public IntervalResult(double agreement, double difference, List<IntervalBlock> blocks) {
        this(agreement, difference, blocks, List.of());
    }
}
