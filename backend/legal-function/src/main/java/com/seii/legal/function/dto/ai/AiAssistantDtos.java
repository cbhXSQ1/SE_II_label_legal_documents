package com.seii.legal.function.dto.ai;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public final class AiAssistantDtos {
    private AiAssistantDtos() {
    }

    public record ChatRequest(
            String conversationId,
            String scopeType,
            String scopeId,
            String action,
            String targetId,
            String message,
            Map<String, Object> pageContext
    ) {
    }

    public record ToolCallView(String id, String name, String arguments) {
    }

    public record TokenUsageView(String promptTokens, String completionTokens, String totalTokens) {
    }

    public record MessageView(
            String messageId,
            int seq,
            String role,
            String content,
            String action,
            List<ToolCallView> toolCalls,
            String toolCallId,
            String model,
            LocalDateTime createdAt
    ) {
    }

    public record ChatResponse(
            String conversationId,
            String title,
            MessageView assistantMessage,
            List<ToolCallView> toolCalls,
            boolean done
    ) {
    }

    public record ToolResultRequest(
            String conversationId,
            String toolCallId,
            String name,
            Object result
    ) {
    }

    public record ConversationSummary(
            String conversationId,
            String title,
            String identity,
            String scopeType,
            String scopeId,
            String scopeName,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            LocalDateTime lastMessageAt,
            int messageCount,
            String lastPreview
    ) {
    }

    public record ConversationDetail(
            ConversationSummary summary,
            List<MessageView> messages
    ) {
    }

    public record WorkspaceView(String contentJson, LocalDateTime updatedAt) {
    }

    public record SaveWorkspaceCommand(
            String taskId,
            String documentId,
            String roundType,
            String contentJson
    ) {
    }

    public record StudentReviewPolicy(boolean aiReviewEnabled, String timing, boolean allowed, String reason) {
    }
}
