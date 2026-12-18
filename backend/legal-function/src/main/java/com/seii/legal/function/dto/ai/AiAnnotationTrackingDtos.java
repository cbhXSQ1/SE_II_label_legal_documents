package com.seii.legal.function.dto.ai;

import java.util.List;
import java.util.Map;

/**
 * AI 标注建议追踪接口请求/响应模型（docs/design/ai-annotation-suggestion-metrics.md v1.2）。
 */
public final class AiAnnotationTrackingDtos {

    private AiAnnotationTrackingDtos() {
    }

    public record CreateAnnotationAiBatchCommand(
            String taskId,
            String documentId,
            String roundType,
            String action,
            String providerId,
            String model,
            String promptVersion,
            List<BatchItem> items
    ) {
    }

    public record BatchItem(
            String clientKey,
            Map<String, Object> content
    ) {
    }

    public record BatchResult(
            String batchId,
            String action,
            List<SuggestionItem> suggestions
    ) {
    }

    public record SuggestionItem(
            String suggestionId,
            String clientKey,
            String coreKey,
            int ordinal
    ) {
    }

    public record RecordAnnotationAiEventCommand(
            String batchId,
            String suggestionId,
            String eventType,
            String beforeKey,
            String afterKey,
            Map<String, Object> metadata
    ) {
    }

    public record EventResult(
            String eventId,
            boolean duplicate,
            String suggestionId,
            String eventType,
            boolean applied,
            boolean removed
    ) {
    }
}
