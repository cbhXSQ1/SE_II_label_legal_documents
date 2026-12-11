package com.seii.legal.function.dto.annotation;

import com.seii.legal.function.support.AnnotationPayloadAdapter;

/**
 * 标注载入视图。{@code diagramId} 是当前轮次已持久化的图示主键，
 * 前端审查/最终版本必须使用该编号，而不是提交内容里的临时图示 id。
 */
public record LoadAnnotationView(
        AnnotationPayloadAdapter.AnnotationContent content,
        boolean submitted,
        String round,
        String diagramId
) {
    public LoadAnnotationView(
            AnnotationPayloadAdapter.AnnotationContent content, boolean submitted, String round) {
        this(content, submitted, round, null);
    }
}
