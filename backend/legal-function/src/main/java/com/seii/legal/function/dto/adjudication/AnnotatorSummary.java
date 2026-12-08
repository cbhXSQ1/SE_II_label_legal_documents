package com.seii.legal.function.dto.adjudication;

/**
 * 区间多人比对中的标注员列：展示真实姓名，禁止再用“甲/乙”这类占位称呼。
 */
public record AnnotatorSummary(
        String id,
        String name
) {
}
