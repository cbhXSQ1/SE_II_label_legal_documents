package com.seii.legal.data.repository;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiBatch;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiEvent;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiSuggestion;
import com.seii.legal.data.entity.AiModels.AiConversation;
import com.seii.legal.data.entity.AiModels.AiMessage;
import com.seii.legal.data.entity.AiModels.AiPreference;
import com.seii.legal.data.entity.AiModels.AiProvider;
import com.seii.legal.data.entity.AiModels.AiWorkspaceDraft;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface AiRepository {
    List<AiProvider> findProviders(String accountId);

    Optional<AiProvider> findProvider(String providerId);

    Optional<AiProvider> findGlobalDefaultProvider();

    Optional<AiPreference> findPreference(String accountId);

    void savePreference(AiPreference preference);

    void clearPreference(String accountId);

    String saveProvider(AiProvider provider);

    void updateProvider(AiProvider provider);

    boolean deleteProvider(String providerId);

    void clearGlobalDefault(String exceptProviderId);

    PageResult<AiConversation> findConversations(
            String accountId, String identity, String scopeType, String scopeId, int page, int size);

    Optional<AiConversation> findConversation(String conversationId);

    void saveConversation(AiConversation conversation);

    void touchConversation(String conversationId, LocalDateTime at);

    void deleteConversation(String conversationId);

    List<AiMessage> findMessages(String conversationId);

    int countChatMessages(String conversationId);

    Optional<String> lastMessagePreview(String conversationId);

    /**
     * 取会话下一个消息序号。生产实现必须对会话行加锁（或原子递增），
     * 且调用方需处于事务中，保证并发写入不会产生 (conversation_id, seq) 冲突。
     */
    int nextMessageSeq(String conversationId);

    void saveMessage(AiMessage message);

    void deleteMessage(String conversationId, String messageId);

    Optional<AiWorkspaceDraft> findWorkspace(
            String accountId, String identity, String taskId, String documentId, String roundType);

    void saveWorkspace(AiWorkspaceDraft draft);

    /**
     * 标注类 AI 动作按会话范围、账号、动作聚合的调用次数，用于分析中心统计。
     * 默认实现返回空列表，兼容现有测试替身。
     */
    default List<AiActionUsage> findAnnotationActionUsage() {
        return List.of();
    }

    /** AI 标注动作调用次数聚合行。 */
    record AiActionUsage(
            String scopeType,
            String scopeId,
            String accountId,
            String action,
            long count
    ) {
    }

    // ------------------------------------------------------------------
    // AI 标注建议追踪（V030）：以下方法均提供 default 实现兼容既有测试替身
    // ------------------------------------------------------------------

    default void supersedeAnnotationAiBatches(
            String taskId, String documentId, RoundType roundType,
            String accountId, String action, LocalDateTime time) {
    }

    default String saveAnnotationAiBatch(AnnotationAiBatch batch) {
        return batch == null ? null : batch.batchId();
    }

    default void updateAnnotationAiBatchStatus(String batchId, String status) {
    }

    default Optional<AnnotationAiBatch> findAnnotationAiBatch(String batchId) {
        return Optional.empty();
    }

    default List<AnnotationAiBatch> findAllAnnotationAiBatches() {
        return List.of();
    }

    default void saveAnnotationAiSuggestions(List<AnnotationAiSuggestion> suggestions) {
    }

    default Optional<AnnotationAiSuggestion> findAnnotationAiSuggestion(String suggestionId) {
        return Optional.empty();
    }

    default List<AnnotationAiSuggestion> findAllAnnotationAiSuggestions() {
        return List.of();
    }

    default List<AnnotationAiSuggestion> findAnnotationAiSuggestionsByBatch(String batchId) {
        return List.of();
    }

    /** 评估后幂等回写建议的 applied/removed/finalOutcome/coincidentalMatch/evaluatedAt。 */
    default void updateAnnotationAiSuggestionOutcomes(List<AnnotationAiSuggestion> suggestions) {
    }

    default String saveAnnotationAiEvent(AnnotationAiEvent event) {
        return event == null ? null : event.eventId();
    }

    default List<AnnotationAiEvent> findAllAnnotationAiEvents() {
        return List.of();
    }

    default List<AnnotationAiEvent> findAnnotationAiEventsBySuggestion(String suggestionId) {
        return List.of();
    }

    default List<AnnotationAiEvent> findAnnotationAiEventsByBatch(String batchId) {
        return List.of();
    }

    /** 标注类 AI 消息逐条明细：用于按模型/供应商聚合调用次数与 Token 用量。 */
    default List<AiMessageUsageRow> findAnnotationMessageUsage() {
        return List.of();
    }

    record AiMessageUsageRow(
            String scopeType,
            String scopeId,
            String accountId,
            String action,
            String model,
            String providerId,
            String usageJson,
            LocalDateTime createdAt
    ) {
    }

    /** 全部 AI 标注栏草稿行（ai_workspace_draft），供分析中心统计草稿数。 */
    default List<AiWorkspaceDraft> findAllWorkspaces() {
        return List.of();
    }
}
