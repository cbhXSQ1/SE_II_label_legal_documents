package com.seii.legal.function.dto.adjudication;

/**
 * 某个标注员在一个原子区间上的取值。
 *
 * <p>{@code covered=false} 表示该标注员在这个区间没有对应元素，通常由切分边界不同导致。
 * {@code type} 与 {@code value} 当前都取元素类型（如 SM、GF），保留两个字段是为了以后
 * 支持“类型之外的值”（例如关系表达式）。</p>
 *
 * <p>{@code elementStart}/{@code elementEnd} 是该标注员实际覆盖该原子区间的 element
 * 起止位置；未覆盖时为 {@code null}，用于展示“同一类型但边界不同”的切分差异。</p>
 */
public record IntervalValue(
        String annotatorId,
        String annotatorName,
        String type,
        String value,
        String detail,
        boolean covered,
        Integer elementStart,
        Integer elementEnd
) {
}
