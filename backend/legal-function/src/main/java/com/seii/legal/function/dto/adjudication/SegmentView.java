package com.seii.legal.function.dto.adjudication;

/**
 * 仲裁页面展示用的切分段落：保留段落编号、原文、类型和起止位置。
 */
public record SegmentView(
        String id,
        String text,
        String type,
        Integer start,
        Integer end
) {
}
