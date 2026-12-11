package com.seii.legal.function.dto.student;

/**
 * 差异行读模型：逐条返回类型 / 对象 / 标准 / 学生 / 说明，页面按列渲染即可，
 * 不需要再把 valueA/valueB 拼成一段文字。
 */
public record DifferenceItemView(
        String type,
        String object,
        String standardValue,
        String studentValue,
        String note,
        Integer startOffset,
        Integer endOffset
) {
}
