package com.seii.legal.function.dto.adjudication;

import java.util.List;

/**
 * 一个原文原子区间的多人标注差异行。
 *
 * <p>{@code conflictId} 固定为 {@code i-<start>-<end>}，与 {@code differenceObject}
 * （{@code <start>:<end>}）一起保证同一原文区间可以被稳定定位、搜索和裁定。</p>
 */
public record IntervalConflict(
        String conflictId,
        int start,
        int end,
        String text,
        String differenceType,
        List<IntervalValue> values,
        boolean decided,
        String selectedAnnotatorId,
        String selectedValue,
        String method,
        String reason
) {
}
