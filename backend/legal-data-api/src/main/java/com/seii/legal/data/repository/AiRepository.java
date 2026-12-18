package com.seii.legal.data.repository;

import com.seii.legal.common.page.PageResult;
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
}
