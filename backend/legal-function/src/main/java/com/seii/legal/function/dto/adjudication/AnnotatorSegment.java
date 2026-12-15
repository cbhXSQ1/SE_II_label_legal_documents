package com.seii.legal.function.dto.adjudication;

/**
 * 某位标注员在切分轮提交的一个原文片段，用于在原文视图按标注员着色。
 */
public record AnnotatorSegment(
        String annotatorId,
        String annotatorName,
        Integer start,
        Integer end,
        String text
) {
}
