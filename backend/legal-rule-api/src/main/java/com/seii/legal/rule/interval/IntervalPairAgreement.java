package com.seii.legal.rule.interval;

/**
 * 两位标注员在本轮次上的区间一致度。
 *
 * <p>与 {@link IntervalResult#agreement()} 使用同一套区间算法和同一批原子区间，
 * 避免“页面展示用区间算法、门禁判定用 token Dice”的两套口径。</p>
 */
public record IntervalPairAgreement(
        String leftAnnotatorId,
        String rightAnnotatorId,
        double agreement
) {
}
