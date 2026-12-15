package com.seii.legal.data.entity;

import java.time.LocalDateTime;
import java.util.List;

/** AI 供应商、对话与消息实体集合。 */
public final class AiModels {
    private AiModels() {
    }

    public record AiProvider(
            String providerId,
            String ownerAccountId,
            String name,
            String adapterType,
            String baseUrl,
            String apiKeyEncrypted,
            String apiKeyMask,
            List<String> models,
            String defaultModel,
            boolean enabled,
            boolean globalDefault,
            String extraConfigJson,
            String createdBy,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public boolean global() {
            return ownerAccountId == null || ownerAccountId.isBlank();
        }
    }

    public record AiPreference(String accountId, String providerId, String model, LocalDateTime updatedAt) {
    }

    public record AiConversation(
            String conversationId,
            String accountId,
            String identity,
            String scopeType,
            String scopeId,
            String title,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            LocalDateTime lastMessageAt
    ) {
    }

    public record AiMessage(
            String messageId,
            String conversationId,
            int seq,
            String role,
            String content,
            String action,
            String contextManifestJson,
            String toolCallsJson,
            String toolCallId,
            String reasoningContent,
            String model,
            String providerId,
            String promptVersion,
            String usageJson,
            LocalDateTime createdAt
    ) {
    }

    public record AiWorkspaceDraft(
            String accountId,
            String identity,
            String taskId,
            String documentId,
            String roundType,
            String contentJson,
            LocalDateTime updatedAt
    ) {
    }
}
