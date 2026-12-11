package com.seii.legal.data.entity;

/**
 * 自动比对产生的一条结构化差异。
 * valueA 表示标准结果，valueB 表示学生结果；startOffset/endOffset 为可选的原文位置。
 */
public record DifferenceItem(
        String type,
        String object,
        String valueA,
        String valueB,
        String note,
        Integer startOffset,
        Integer endOffset
) {

    public DifferenceItem(String type, String object, String valueA, String valueB, String note) {
        this(type, object, valueA, valueB, note, null, null);
    }
}
