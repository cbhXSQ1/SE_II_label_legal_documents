package com.seii.legal.data.entity;

import java.time.LocalDateTime;
import java.util.List;

public record DiagramReview(
        String reviewId,
        String taskId,
        String documentId,
        String diagramId,
        String reviewerId,
        LocalDateTime reviewedAt,
        String result,
        List<String> errors,
        String roundId
) {
    /** 兼容旧数据/旧测试：历史审查记录没有轮次编号。 */
    public DiagramReview(
            String reviewId,
            String taskId,
            String documentId,
            String diagramId,
            String reviewerId,
            LocalDateTime reviewedAt,
            String result,
            List<String> errors) {
        this(reviewId, taskId, documentId, diagramId, reviewerId, reviewedAt, result, errors, null);
    }
}
