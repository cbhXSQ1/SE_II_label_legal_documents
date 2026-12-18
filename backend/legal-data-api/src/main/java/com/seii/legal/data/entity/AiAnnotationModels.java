package com.seii.legal.data.entity;

import java.time.LocalDateTime;

/**
 * AI 标注建议追踪实体集合：批次、建议单元与生命周期事件。
 * 口径基线见 docs/design/ai-annotation-suggestion-metrics.md（v1.2）。
 */
public final class AiAnnotationModels {

    private AiAnnotationModels() {
    }

    public record AnnotationAiBatch(
            String batchId,
            String taskId,
            String documentId,
            String roundId,
            String roundType,
            String accountId,
            String identity,
            String action,
            String providerId,
            String model,
            String promptVersion,
            String usageJson,
            int itemCount,
            String status,
            LocalDateTime generatedAt
    ) {
    }

    public record AnnotationAiSuggestion(
            String suggestionId,
            String batchId,
            String action,
            int ordinal,
            String coreKey,
            int coreKeyVersion,
            String contentJson,
            boolean applied,
            boolean removed,
            String finalOutcome,
            boolean coincidentalMatch,
            String matchedSubmissionItem,
            LocalDateTime createdAt,
            LocalDateTime evaluatedAt
    ) {
    }

    public record AnnotationAiEvent(
            String eventId,
            String suggestionId,
            String batchId,
            String taskId,
            String documentId,
            String roundType,
            String accountId,
            String action,
            String eventType,
            String beforeKey,
            String afterKey,
            String metadataJson,
            LocalDateTime createdAt
    ) {
    }
}
