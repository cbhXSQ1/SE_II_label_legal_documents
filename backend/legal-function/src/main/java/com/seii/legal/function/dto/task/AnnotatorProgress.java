package com.seii.legal.function.dto.task;

public record AnnotatorProgress(
        String id,
        String name,
        String submittedAt,
        String status,
        String returnReason
) {
    /** 兼容旧调用：未退回时退回原因为 null。 */
    public AnnotatorProgress(String id, String name, String submittedAt, String status) {
        this(id, name, submittedAt, status, null);
    }
}
