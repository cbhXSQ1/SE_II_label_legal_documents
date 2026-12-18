package com.seii.legal.data.mysql;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.seii.legal.data.repository.AiRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcAiRepository implements AiRepository {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final RowMapper<AiProvider> PROVIDER = (rs, i) -> new AiProvider(
            rs.getString("provider_id"), rs.getString("owner_account_id"), rs.getString("name"),
            rs.getString("adapter_type"), rs.getString("base_url"), rs.getString("api_key_enc"),
            rs.getString("api_key_mask"), decodeList(rs.getString("models_json")),
            rs.getString("default_model"), rs.getBoolean("enabled"), rs.getBoolean("is_global_default"),
            rs.getString("extra_config_json"), rs.getString("created_by"),
            rs.getObject("created_at", LocalDateTime.class), rs.getObject("updated_at", LocalDateTime.class));
    private static final RowMapper<AiConversation> CONVERSATION = (rs, i) -> new AiConversation(
            rs.getString("conversation_id"), rs.getString("account_id"), rs.getString("identity"),
            rs.getString("scope_type"), rs.getString("scope_id"), rs.getString("title"),
            rs.getObject("created_at", LocalDateTime.class), rs.getObject("updated_at", LocalDateTime.class),
            rs.getObject("last_message_at", LocalDateTime.class));
    private static final RowMapper<AiMessage> MESSAGE = (rs, i) -> new AiMessage(
            rs.getString("message_id"), rs.getString("conversation_id"), rs.getInt("seq"),
            rs.getString("role"), rs.getString("content"), rs.getString("action"),
            rs.getString("context_manifest_json"), rs.getString("tool_calls_json"),
            rs.getString("tool_call_id"), rs.getString("reasoning_content"), rs.getString("model"),
            rs.getString("provider_id"), rs.getString("prompt_version"), rs.getString("usage_json"),
            rs.getObject("created_at", LocalDateTime.class));
    private static final RowMapper<AnnotationAiBatch> ANNOTATION_AI_BATCH = (rs, i) -> new AnnotationAiBatch(
            rs.getString("batch_id"), rs.getString("task_id"), rs.getString("document_id"),
            rs.getString("round_id"), rs.getString("round_type"), rs.getString("account_id"),
            rs.getString("identity"), rs.getString("action"), rs.getString("provider_id"),
            rs.getString("model"), rs.getString("prompt_version"), rs.getString("usage_json"),
            rs.getInt("item_count"), rs.getString("status"),
            rs.getObject("generated_at", LocalDateTime.class));
    private static final RowMapper<AnnotationAiSuggestion> ANNOTATION_AI_SUGGESTION = (rs, i) ->
            new AnnotationAiSuggestion(
                    rs.getString("suggestion_id"), rs.getString("batch_id"), rs.getString("action"),
                    rs.getInt("ordinal"), rs.getString("core_key"), rs.getInt("core_key_version"),
                    rs.getString("content_json"), rs.getBoolean("applied"), rs.getBoolean("removed"),
                    rs.getString("final_outcome"), rs.getBoolean("coincidental_match"),
                    rs.getString("matched_submission_item"),
                    rs.getObject("created_at", LocalDateTime.class),
                    rs.getObject("evaluated_at", LocalDateTime.class));
    private static final RowMapper<AnnotationAiEvent> ANNOTATION_AI_EVENT = (rs, i) ->
            new AnnotationAiEvent(
                    rs.getString("event_id"), rs.getString("suggestion_id"), rs.getString("batch_id"),
                    rs.getString("task_id"), rs.getString("document_id"), rs.getString("round_type"),
                    rs.getString("account_id"), rs.getString("action"), rs.getString("event_type"),
                    rs.getString("before_key"), rs.getString("after_key"),
                    rs.getString("metadata_json"),
                    rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public JdbcAiRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<AiProvider> findProviders(String accountId) {
        return jdbc.query("""
                SELECT * FROM ai_provider
                WHERE owner_account_id IS NULL OR owner_account_id = ?
                ORDER BY (owner_account_id IS NULL) DESC, name, created_at
                """, PROVIDER, accountId);
    }

    @Override
    public Optional<AiProvider> findProvider(String providerId) {
        return jdbc.query("SELECT * FROM ai_provider WHERE provider_id = ?", PROVIDER, providerId)
                .stream().findFirst();
    }

    @Override
    public Optional<AiProvider> findGlobalDefaultProvider() {
        return jdbc.query("""
                SELECT * FROM ai_provider
                WHERE owner_account_id IS NULL AND is_global_default = 1 AND enabled = 1
                ORDER BY updated_at DESC LIMIT 1
                """, PROVIDER).stream().findFirst();
    }

    @Override
    public Optional<AiPreference> findPreference(String accountId) {
        return jdbc.query("SELECT * FROM ai_user_preference WHERE account_id = ?",
                (rs, i) -> new AiPreference(rs.getString("account_id"), rs.getString("provider_id"),
                        rs.getString("model"), rs.getObject("updated_at", LocalDateTime.class)),
                accountId).stream().findFirst();
    }

    @Override
    public void savePreference(AiPreference preference) {
        jdbc.update("""
                INSERT INTO ai_user_preference(account_id, provider_id, model, updated_at)
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE provider_id=VALUES(provider_id), model=VALUES(model),
                    updated_at=VALUES(updated_at)
                """, preference.accountId(), preference.providerId(), preference.model(), preference.updatedAt());
    }

    @Override
    public void clearPreference(String accountId) {
        jdbc.update("DELETE FROM ai_user_preference WHERE account_id = ?", accountId);
    }

    @Override
    public String saveProvider(AiProvider provider) {
        String id = JdbcRows.id(provider.providerId());
        jdbc.update("""
                INSERT INTO ai_provider(provider_id, owner_account_id, name, adapter_type, base_url,
                    api_key_enc, api_key_mask, models_json, default_model, enabled, is_global_default,
                    extra_config_json, created_by, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, provider.ownerAccountId(), provider.name(), provider.adapterType(),
                provider.baseUrl(), provider.apiKeyEncrypted(), provider.apiKeyMask(),
                encodeList(provider.models()), provider.defaultModel(), provider.enabled(),
                provider.globalDefault(), provider.extraConfigJson(), provider.createdBy(),
                provider.createdAt(), provider.updatedAt());
        return id;
    }

    @Override
    public void updateProvider(AiProvider provider) {
        jdbc.update("""
                UPDATE ai_provider SET name=?, adapter_type=?, base_url=?, api_key_enc=?, api_key_mask=?,
                    models_json=?, default_model=?, enabled=?, is_global_default=?, extra_config_json=?,
                    updated_at=? WHERE provider_id=?
                """, provider.name(), provider.adapterType(), provider.baseUrl(),
                provider.apiKeyEncrypted(), provider.apiKeyMask(), encodeList(provider.models()),
                provider.defaultModel(), provider.enabled(), provider.globalDefault(),
                provider.extraConfigJson(), provider.updatedAt(), provider.providerId());
    }

    @Override
    public boolean deleteProvider(String providerId) {
        return jdbc.update("DELETE FROM ai_provider WHERE provider_id = ?", providerId) > 0;
    }

    @Override
    public void clearGlobalDefault(String exceptProviderId) {
        jdbc.update("UPDATE ai_provider SET is_global_default = 0 WHERE owner_account_id IS NULL AND provider_id <> ?",
                exceptProviderId == null ? "" : exceptProviderId);
    }

    @Override
    public PageResult<AiConversation> findConversations(
            String accountId, String identity, String scopeType, String scopeId, int page, int size) {
        String where = """
                ai_conversation
                WHERE account_id = ? AND (? IS NULL OR identity = ?)
                  AND (? IS NULL OR scope_type = ?)
                  AND (? IS NULL OR scope_id = ?)
                """;
        return JdbcRows.page(jdbc, CONVERSATION, where, "updated_at DESC, conversation_id DESC", page, size,
                accountId, identity, identity, scopeType, scopeType, scopeId, scopeId);
    }

    @Override
    public Optional<AiConversation> findConversation(String conversationId) {
        return jdbc.query("SELECT * FROM ai_conversation WHERE conversation_id = ?",
                CONVERSATION, conversationId).stream().findFirst();
    }

    @Override
    public void saveConversation(AiConversation conversation) {
        jdbc.update("""
                INSERT INTO ai_conversation(conversation_id, account_id, identity, scope_type, scope_id,
                    title, created_at, updated_at, last_message_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, conversation.conversationId(), conversation.accountId(), conversation.identity(),
                conversation.scopeType(), conversation.scopeId(), conversation.title(),
                conversation.createdAt(), conversation.updatedAt(), conversation.lastMessageAt());
    }

    @Override
    public void touchConversation(String conversationId, LocalDateTime at) {
        jdbc.update("UPDATE ai_conversation SET updated_at = ?, last_message_at = ? WHERE conversation_id = ?",
                at, at, conversationId);
    }

    @Override
    public void deleteConversation(String conversationId) {
        jdbc.update("DELETE FROM ai_conversation WHERE conversation_id = ?", conversationId);
    }

    @Override
    public List<AiMessage> findMessages(String conversationId) {
        return jdbc.query("SELECT * FROM ai_message WHERE conversation_id = ? ORDER BY seq",
                MESSAGE, conversationId);
    }

    @Override
    public int countChatMessages(String conversationId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM ai_message
                WHERE conversation_id = ? AND role IN ('user', 'assistant')
                  AND (role <> 'assistant' OR (content IS NOT NULL AND content <> ''))
                  AND (action IS NULL OR action <> 'GUIDE_CONTEXT')
                """, Integer.class, conversationId);
        return count == null ? 0 : count;
    }

    @Override
    public Optional<String> lastMessagePreview(String conversationId) {
        return jdbc.query("""
                SELECT content FROM ai_message
                WHERE conversation_id = ? AND role IN ('user','assistant')
                  AND content IS NOT NULL AND content <> ''
                  AND (action IS NULL OR action <> 'GUIDE_CONTEXT')
                ORDER BY seq DESC LIMIT 1
                """, (rs, i) -> rs.getString(1), conversationId).stream().findFirst();
    }

    @Override
    public int nextMessageSeq(String conversationId) {
        // 锁定会话行，串行化同一对话内的序号分配；调用方必须在事务中以保证锁持有到提交。
        jdbc.queryForList("SELECT conversation_id FROM ai_conversation WHERE conversation_id = ? FOR UPDATE",
                String.class, conversationId);
        Integer max = jdbc.queryForObject(
                "SELECT COALESCE(MAX(seq), 0) FROM ai_message WHERE conversation_id = ?",
                Integer.class, conversationId);
        return (max == null ? 0 : max) + 1;
    }

    @Override
    public void saveMessage(AiMessage message) {
        jdbc.update("""
                INSERT INTO ai_message(message_id, conversation_id, seq, role, content, action,
                    context_manifest_json, tool_calls_json, tool_call_id, reasoning_content, model,
                    provider_id, prompt_version, usage_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, message.messageId(), message.conversationId(), message.seq(), message.role(),
                message.content(), message.action(), message.contextManifestJson(),
                message.toolCallsJson(), message.toolCallId(), message.reasoningContent(),
                message.model(), message.providerId(), message.promptVersion(), message.usageJson(),
                message.createdAt());
    }

    @Override
    public void deleteMessage(String conversationId, String messageId) {
        jdbc.update("DELETE FROM ai_message WHERE conversation_id = ? AND message_id = ?",
                conversationId, messageId);
    }

    @Override
    public Optional<AiWorkspaceDraft> findWorkspace(
            String accountId, String identity, String taskId, String documentId, String roundType) {
        return jdbc.query("""
                SELECT * FROM ai_workspace_draft
                WHERE account_id=? AND identity=? AND task_id=? AND document_id=? AND round_type=?
                """, (rs, i) -> new AiWorkspaceDraft(rs.getString("account_id"), rs.getString("identity"),
                        rs.getString("task_id"), rs.getString("document_id"), rs.getString("round_type"),
                        rs.getString("content_json"), rs.getObject("updated_at", LocalDateTime.class)),
                accountId, identity, taskId, documentId, roundType).stream().findFirst();
    }

    @Override
    public void saveWorkspace(AiWorkspaceDraft draft) {
        jdbc.update("""
                INSERT INTO ai_workspace_draft(account_id, identity, task_id, document_id, round_type,
                    content_json, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE content_json=VALUES(content_json), updated_at=VALUES(updated_at)
                """, draft.accountId(), draft.identity(), draft.taskId(), draft.documentId(),
                draft.roundType(), draft.contentJson(), draft.updatedAt());
    }

    @Override
    public List<AiActionUsage> findAnnotationActionUsage() {
        return jdbc.query("""
                SELECT c.scope_type, c.scope_id, c.account_id, m.action, COUNT(*) AS action_count
                FROM ai_message m
                JOIN ai_conversation c ON c.conversation_id = m.conversation_id
                WHERE m.action IN ('CUTTING_ANNOTATE', 'ELEMENT_ANNOTATE', 'RELATION_ANNOTATE', 'STRUCTURED_ANNOTATE')
                GROUP BY c.scope_type, c.scope_id, c.account_id, m.action
                ORDER BY c.scope_type, c.scope_id, c.account_id, m.action
                """, (rs, index) -> new AiActionUsage(
                rs.getString("scope_type"),
                rs.getString("scope_id"),
                rs.getString("account_id"),
                rs.getString("action"),
                rs.getLong("action_count")));
    }

    @Override
    public void supersedeAnnotationAiBatches(
            String taskId, String documentId, RoundType roundType,
            String accountId, String action, LocalDateTime time) {
        jdbc.update("""
                UPDATE annotation_ai_batch SET status = 'SUPERSEDED'
                WHERE task_id = ? AND document_id = ? AND round_type = ? AND account_id = ?
                  AND action = ? AND status = 'ACTIVE'
                """, taskId, documentId, roundType == null ? null : roundType.name(),
                accountId, action);
    }

    @Override
    public String saveAnnotationAiBatch(AnnotationAiBatch batch) {
        String id = JdbcRows.id(batch.batchId());
        jdbc.update("""
                INSERT INTO annotation_ai_batch
                    (batch_id, task_id, document_id, round_id, round_type, account_id, identity,
                     action, provider_id, model, prompt_version, usage_json, item_count, status,
                     generated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, batch.taskId(), batch.documentId(), batch.roundId(), batch.roundType(),
                batch.accountId(), batch.identity(), batch.action(), batch.providerId(),
                batch.model(), batch.promptVersion(), batch.usageJson(), batch.itemCount(),
                batch.status(), batch.generatedAt());
        return id;
    }

    @Override
    public void updateAnnotationAiBatchStatus(String batchId, String status) {
        jdbc.update("UPDATE annotation_ai_batch SET status = ? WHERE batch_id = ?", status, batchId);
    }

    @Override
    public Optional<AnnotationAiBatch> findAnnotationAiBatch(String batchId) {
        return jdbc.query("SELECT * FROM annotation_ai_batch WHERE batch_id = ?",
                ANNOTATION_AI_BATCH, batchId).stream().findFirst();
    }

    @Override
    public List<AnnotationAiBatch> findAllAnnotationAiBatches() {
        return jdbc.query("""
                SELECT * FROM annotation_ai_batch ORDER BY generated_at, batch_id
                """, ANNOTATION_AI_BATCH);
    }

    @Override
    public void saveAnnotationAiSuggestions(List<AnnotationAiSuggestion> suggestions) {
        if (suggestions == null || suggestions.isEmpty()) {
            return;
        }
        for (AnnotationAiSuggestion suggestion : suggestions) {
            if (suggestion == null) {
                continue;
            }
            String id = JdbcRows.id(suggestion.suggestionId());
            jdbc.update("""
                    INSERT INTO annotation_ai_suggestion
                        (suggestion_id, batch_id, action, ordinal, core_key, core_key_version,
                         content_json, applied, removed, final_outcome, coincidental_match,
                         matched_submission_item, created_at, evaluated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, suggestion.batchId(), suggestion.action(), suggestion.ordinal(),
                    suggestion.coreKey(), suggestion.coreKeyVersion(), suggestion.contentJson(),
                    suggestion.applied(), suggestion.removed(),
                    suggestion.finalOutcome() == null ? "PENDING" : suggestion.finalOutcome(),
                    suggestion.coincidentalMatch(), suggestion.matchedSubmissionItem(),
                    suggestion.createdAt(), suggestion.evaluatedAt());
        }
    }

    @Override
    public Optional<AnnotationAiSuggestion> findAnnotationAiSuggestion(String suggestionId) {
        return jdbc.query("SELECT * FROM annotation_ai_suggestion WHERE suggestion_id = ?",
                ANNOTATION_AI_SUGGESTION, suggestionId).stream().findFirst();
    }

    @Override
    public List<AnnotationAiSuggestion> findAllAnnotationAiSuggestions() {
        return jdbc.query("""
                SELECT * FROM annotation_ai_suggestion ORDER BY batch_id, ordinal, suggestion_id
                """, ANNOTATION_AI_SUGGESTION);
    }

    @Override
    public List<AnnotationAiSuggestion> findAnnotationAiSuggestionsByBatch(String batchId) {
        return jdbc.query("""
                SELECT * FROM annotation_ai_suggestion WHERE batch_id = ?
                ORDER BY ordinal, suggestion_id
                """, ANNOTATION_AI_SUGGESTION, batchId);
    }

    @Override
    public void updateAnnotationAiSuggestionOutcomes(List<AnnotationAiSuggestion> suggestions) {
        if (suggestions == null || suggestions.isEmpty()) {
            return;
        }
        for (AnnotationAiSuggestion suggestion : suggestions) {
            if (suggestion == null || suggestion.suggestionId() == null
                    || suggestion.suggestionId().isBlank()) {
                continue;
            }
            jdbc.update("""
                    UPDATE annotation_ai_suggestion
                    SET applied = ?, removed = ?, final_outcome = ?, coincidental_match = ?,
                        matched_submission_item = ?, evaluated_at = ?
                    WHERE suggestion_id = ?
                    """, suggestion.applied(), suggestion.removed(),
                    suggestion.finalOutcome() == null ? "PENDING" : suggestion.finalOutcome(),
                    suggestion.coincidentalMatch(), suggestion.matchedSubmissionItem(),
                    suggestion.evaluatedAt(), suggestion.suggestionId());
        }
    }

    @Override
    public String saveAnnotationAiEvent(AnnotationAiEvent event) {
        String id = JdbcRows.id(event.eventId());
        jdbc.update("""
                INSERT INTO annotation_ai_event
                    (event_id, suggestion_id, batch_id, task_id, document_id, round_type,
                     account_id, action, event_type, before_key, after_key, metadata_json,
                     created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, event.suggestionId(), event.batchId(), event.taskId(),
                event.documentId(), event.roundType(), event.accountId(), event.action(),
                event.eventType(), event.beforeKey(), event.afterKey(), event.metadataJson(),
                event.createdAt());
        return id;
    }

    @Override
    public List<AnnotationAiEvent> findAllAnnotationAiEvents() {
        return jdbc.query("""
                SELECT * FROM annotation_ai_event ORDER BY created_at, event_id
                """, ANNOTATION_AI_EVENT);
    }

    @Override
    public List<AnnotationAiEvent> findAnnotationAiEventsBySuggestion(String suggestionId) {
        return jdbc.query("""
                SELECT * FROM annotation_ai_event WHERE suggestion_id = ?
                ORDER BY created_at, event_id
                """, ANNOTATION_AI_EVENT, suggestionId);
    }

    @Override
    public List<AnnotationAiEvent> findAnnotationAiEventsByBatch(String batchId) {
        return jdbc.query("""
                SELECT * FROM annotation_ai_event WHERE batch_id = ?
                ORDER BY created_at, event_id
                """, ANNOTATION_AI_EVENT, batchId);
    }

    @Override
    public List<AiMessageUsageRow> findAnnotationMessageUsage() {
        return jdbc.query("""
                SELECT c.scope_type, c.scope_id, c.account_id, m.action, m.model, m.provider_id,
                       m.usage_json, m.created_at
                FROM ai_message m
                JOIN ai_conversation c ON c.conversation_id = m.conversation_id
                WHERE m.action IN ('CUTTING_ANNOTATE', 'ELEMENT_ANNOTATE',
                                   'RELATION_ANNOTATE', 'STRUCTURED_ANNOTATE')
                ORDER BY m.created_at, m.message_id
                """, (rs, i) -> new AiMessageUsageRow(
                rs.getString("scope_type"), rs.getString("scope_id"), rs.getString("account_id"),
                rs.getString("action"), rs.getString("model"), rs.getString("provider_id"),
                rs.getString("usage_json"), rs.getObject("created_at", LocalDateTime.class)));
    }

    @Override
    public List<AiWorkspaceDraft> findAllWorkspaces() {
        return jdbc.query("""
                SELECT * FROM ai_workspace_draft
                ORDER BY task_id, document_id, account_id, round_type, updated_at
                """, (rs, i) -> new AiWorkspaceDraft(
                rs.getString("account_id"), rs.getString("identity"), rs.getString("task_id"),
                rs.getString("document_id"), rs.getString("round_type"),
                rs.getString("content_json"), rs.getObject("updated_at", LocalDateTime.class)));
    }

    private static List<String> decodeList(String value) {
        if (value == null || value.isBlank()) return List.of();
        try {
            List<String> list = MAPPER.readValue(value, new TypeReference<List<String>>() {});
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String encodeList(List<String> list) {
        try {
            return MAPPER.writeValueAsString(list == null ? new ArrayList<>() : list);
        } catch (Exception e) {
            return "[]";
        }
    }
}
