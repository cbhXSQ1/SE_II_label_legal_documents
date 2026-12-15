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

    List<AiMessage> findMessages(String conversationId);

    int countChatMessages(String conversationId);

    Optional<String> lastMessagePreview(String conversationId);

    int nextMessageSeq(String conversationId);

    void saveMessage(AiMessage message);

    Optional<AiWorkspaceDraft> findWorkspace(
            String accountId, String identity, String taskId, String documentId, String roundType);

    void saveWorkspace(AiWorkspaceDraft draft);
}
