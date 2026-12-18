package com.seii.legal.function.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiBatch;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiEvent;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiSuggestion;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AiRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.BatchItem;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.BatchResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.CreateAnnotationAiBatchCommand;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.EventResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.RecordAnnotationAiEventCommand;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.SuggestionItem;
import com.seii.legal.function.support.AiSuggestionKeys;
import com.seii.legal.rule.identity.IdentityRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

/**
 * AI 标注建议追踪写入服务：批次/建议生成埋点与 APPLIED/MODIFIED/REJECTED 事件。
 */
@Service
public class AnnotationAiTrackingService {

    private static final String ONLY_ANNOTATOR = "只有标注员可以记录 AI 建议";
    private static final Set<String> ALLOWED_EVENT_TYPES = Set.of("APPLIED", "MODIFIED", "REJECTED");

    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final IdentityRule identityRule;
    private final TaskRepository taskRepository;
    private final AiRepository aiRepository;
    private final ObjectMapper objectMapper;

    public AnnotationAiTrackingService(
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            IdentityRule identityRule,
            TaskRepository taskRepository,
            AiRepository aiRepository,
            ObjectMapper objectMapper) {
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.identityRule = identityRule;
        this.taskRepository = taskRepository;
        this.aiRepository = aiRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AppResult<BatchResult> createBatch(
            String credential, CreateAnnotationAiBatchCommand command) {
        Auth auth = authenticateAnnotator(credential);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command == null) {
            return AppResult.fail("请求不能为空");
        }
        String taskId = trimToNull(command.taskId());
        String documentId = trimToNull(command.documentId());
        if (taskId == null || documentId == null) {
            return AppResult.fail("任务或文书不能为空");
        }
        RoundType roundType = parseRoundType(command.roundType());
        if (roundType == null) {
            return AppResult.fail("无效的轮次类型");
        }
        String action = AiSuggestionKeys.normalizeAction(command.action());
        if (action == null) {
            return AppResult.fail("不支持的 AI 标注环节");
        }
        Optional<AnnotationTask> foundTask = taskRepository.findById(taskId);
        AnnotationTask task = foundTask == null ? null : foundTask.orElse(null);
        if (task == null) {
            return AppResult.fail("任务不存在");
        }
        if (task.status() == TaskStatus.DRAFT || task.status() == TaskStatus.WITHDRAWN) {
            return AppResult.fail("任务尚未发布或已撤回");
        }
        String accountId = auth.account().accountId();
        if (task.annotatorIds() == null || !task.annotatorIds().contains(accountId)) {
            return AppResult.fail("只有本任务标注员可以记录 AI 建议");
        }
        if (!taskDocumentIds(task).contains(documentId)) {
            return AppResult.fail("文书不属于该任务");
        }

        List<ValidItem> validItems = new ArrayList<>();
        Set<String> seenCoreKeys = new LinkedHashSet<>();
        if (command.items() != null) {
            for (BatchItem item : command.items()) {
                if (item == null || item.content() == null) {
                    continue;
                }
                String coreKey = coreKeyOf(action, item.content());
                if (coreKey == null || coreKey.isBlank()) {
                    continue;
                }
                if (!seenCoreKeys.add(coreKey)) {
                    continue;
                }
                validItems.add(new ValidItem(item.clientKey(), item.content(), coreKey));
            }
        }
        if (validItems.isEmpty()) {
            return AppResult.fail("没有可记录的有效 AI 建议");
        }

        LocalDateTime now = LocalDateTime.now();
        String roundId = null;
        try {
            Optional<com.seii.legal.data.entity.TaskRound> currentRound =
                    taskRepository.findCurrentRound(taskId, documentId, roundType);
            roundId = currentRound == null ? null
                    : currentRound.map(round -> round.roundId()).orElse(null);
        } catch (RuntimeException ignored) {
            // 当前轮次解析失败不阻断建议埋点，round_id 允许为空。
        }
        String batchId = UUID.randomUUID().toString();
        AnnotationAiBatch batch = new AnnotationAiBatch(
                batchId,
                taskId,
                documentId,
                roundId,
                roundType.name(),
                accountId,
                auth.user().identity() == null ? IdentityType.ANNOTATOR.name()
                        : auth.user().identity().name(),
                action,
                trimToNull(command.providerId()),
                trimToNull(command.model()),
                trimToNull(command.promptVersion()),
                null,
                validItems.size(),
                "ACTIVE",
                now);
        List<AnnotationAiSuggestion> suggestions = new ArrayList<>(validItems.size());
        List<SuggestionItem> responseItems = new ArrayList<>(validItems.size());
        for (int index = 0; index < validItems.size(); index++) {
            ValidItem item = validItems.get(index);
            String suggestionId = UUID.randomUUID().toString();
            suggestions.add(new AnnotationAiSuggestion(
                    suggestionId,
                    batchId,
                    action,
                    index,
                    item.coreKey(),
                    1,
                    toJson(item.content()),
                    false,
                    false,
                    "PENDING",
                    false,
                    null,
                    now,
                    null));
            responseItems.add(new SuggestionItem(
                    suggestionId, item.clientKey(), item.coreKey(), index));
        }
        try {
            aiRepository.supersedeAnnotationAiBatches(taskId, documentId, roundType,
                    accountId, action, now);
            aiRepository.saveAnnotationAiBatch(batch);
            aiRepository.saveAnnotationAiSuggestions(suggestions);
        } catch (RuntimeException failure) {
            markRollbackOnly();
            return AppResult.fail("保存 AI 建议批次失败");
        }
        return AppResult.ok(new BatchResult(batchId, action, List.copyOf(responseItems)));
    }

    @Transactional
    public AppResult<EventResult> recordEvent(
            String credential, RecordAnnotationAiEventCommand command) {
        Auth auth = authenticateAnnotator(credential);
        if (auth.error() != null) {
            return AppResult.fail(auth.error());
        }
        if (command == null) {
            return AppResult.fail("请求不能为空");
        }
        String batchId = trimToNull(command.batchId());
        String suggestionId = trimToNull(command.suggestionId());
        if (batchId == null || suggestionId == null) {
            return AppResult.fail("批次或建议标识不能为空");
        }
        String eventType = trimToNull(command.eventType());
        eventType = eventType == null ? null : eventType.toUpperCase(Locale.ROOT);
        if (eventType == null || !ALLOWED_EVENT_TYPES.contains(eventType)) {
            return AppResult.fail("不支持的事件类型");
        }
        Optional<AnnotationAiBatch> foundBatch = aiRepository.findAnnotationAiBatch(batchId);
        AnnotationAiBatch batch = foundBatch == null ? null : foundBatch.orElse(null);
        if (batch == null) {
            return AppResult.fail("AI 建议批次不存在");
        }
        String accountId = auth.account().accountId();
        if (batch.accountId() == null || !batch.accountId().equals(accountId)) {
            return AppResult.fail("无权操作该 AI 建议批次");
        }
        Optional<AnnotationAiSuggestion> foundSuggestion =
                aiRepository.findAnnotationAiSuggestion(suggestionId);
        AnnotationAiSuggestion suggestion = foundSuggestion == null
                ? null : foundSuggestion.orElse(null);
        if (suggestion == null) {
            return AppResult.fail("AI 建议不存在");
        }
        if (!batchId.equals(suggestion.batchId())) {
            return AppResult.fail("AI 建议不属于该批次");
        }

        List<AnnotationAiEvent> existingEvents = safeList(
                aiRepository.findAnnotationAiEventsBySuggestion(suggestionId));
        EventState state = replayState(suggestion, existingEvents);
        if ("APPLIED".equals(eventType) && state.applied() && !state.removed()) {
            String existingEventId = existingEvents.stream()
                    .filter(event -> event != null && "APPLIED".equalsIgnoreCase(event.eventType()))
                    .reduce((first, second) -> second)
                    .map(AnnotationAiEvent::eventId)
                    .orElse(null);
            return AppResult.ok(new EventResult(existingEventId, true, suggestionId,
                    eventType, true, false));
        }

        LocalDateTime now = LocalDateTime.now();
        String eventId = UUID.randomUUID().toString();
        String action = AiSuggestionKeys.normalizeAction(batch.action());
        if (action == null) {
            action = AiSuggestionKeys.normalizeAction(suggestion.action());
        }
        AnnotationAiEvent event = new AnnotationAiEvent(
                eventId,
                suggestionId,
                batchId,
                batch.taskId(),
                batch.documentId(),
                batch.roundType(),
                accountId,
                action == null ? "" : action,
                eventType,
                trimToNull(command.beforeKey()),
                trimToNull(command.afterKey()),
                command.metadata() == null ? null : toJson(command.metadata()),
                now);
        boolean applied = state.applied();
        boolean removed = state.removed();
        if ("APPLIED".equals(eventType)) {
            applied = true;
            removed = false;
        } else if ("REJECTED".equals(eventType)) {
            removed = true;
        }
        AnnotationAiSuggestion updated = new AnnotationAiSuggestion(
                suggestion.suggestionId(),
                suggestion.batchId(),
                suggestion.action(),
                suggestion.ordinal(),
                suggestion.coreKey(),
                suggestion.coreKeyVersion(),
                suggestion.contentJson(),
                applied,
                removed,
                suggestion.finalOutcome(),
                suggestion.coincidentalMatch(),
                suggestion.matchedSubmissionItem(),
                suggestion.createdAt(),
                suggestion.evaluatedAt());
        try {
            String savedId = aiRepository.saveAnnotationAiEvent(event);
            if ("APPLIED".equals(eventType) || "REJECTED".equals(eventType)) {
                aiRepository.updateAnnotationAiSuggestionOutcomes(List.of(updated));
            }
            return AppResult.ok(new EventResult(
                    savedId == null || savedId.isBlank() ? eventId : savedId,
                    false, suggestionId, eventType, applied, removed));
        } catch (RuntimeException failure) {
            markRollbackOnly();
            return AppResult.fail("记录 AI 建议事件失败");
        }
    }

    private static void markRollbackOnly() {
        try {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        } catch (RuntimeException ignored) {
            // 无活动事务（单测直接调用）时忽略。
        }
    }

    private String coreKeyOf(String action, Map<String, Object> content) {
        return switch (action) {
            case AiSuggestionKeys.ACTION_CUTTING -> AiSuggestionKeys.cutCoreKey(content);
            case AiSuggestionKeys.ACTION_ELEMENT -> AiSuggestionKeys.elementCoreKey(content);
            case AiSuggestionKeys.ACTION_RELATION -> AiSuggestionKeys.relationCoreKey(content);
            default -> null;
        };
    }

    private static EventState replayState(
            AnnotationAiSuggestion suggestion, List<AnnotationAiEvent> events) {
        boolean applied = suggestion != null && suggestion.applied();
        boolean removed = suggestion != null && suggestion.removed();
        if (events == null) {
            return new EventState(applied, removed);
        }
        List<AnnotationAiEvent> sorted = new ArrayList<>(events);
        sorted.sort(Comparator
                .comparing((AnnotationAiEvent event) -> event.createdAt(),
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(event -> event.eventId() == null ? "" : event.eventId()));
        for (AnnotationAiEvent event : sorted) {
            if (event == null || event.eventType() == null) {
                continue;
            }
            String type = event.eventType().trim().toUpperCase(Locale.ROOT);
            if ("APPLIED".equals(type)) {
                applied = true;
                removed = false;
            } else if ("REJECTED".equals(type) || "REMOVED".equals(type)) {
                removed = true;
            }
        }
        return new EventState(applied, removed);
    }

    private Auth authenticateAnnotator(String credential) {
        Optional<LoginUser> foundUser = sessionRepository.findByCredential(credential);
        LoginUser user = foundUser == null ? null : foundUser.orElse(null);
        if (user == null) {
            return new Auth(null, null, "登录已失效，请重新登录");
        }
        Optional<Account> foundAccount = accountRepository.findById(user.accountId());
        Account account = foundAccount == null ? null : foundAccount.orElse(null);
        if (account == null) {
            return new Auth(user, null, "账号不存在");
        }
        if (!identityRule.isEnabled(account)) {
            return new Auth(user, account, "账号已停用，请联系管理员");
        }
        if (user.identity() != IdentityType.ANNOTATOR
                || !identityRule.hasRole(account, IdentityType.ANNOTATOR)) {
            return new Auth(user, account, ONLY_ANNOTATOR);
        }
        return new Auth(user, account, null);
    }

    private static RoundType parseRoundType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return RoundType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static List<String> taskDocumentIds(AnnotationTask task) {
        if (task == null || task.documentIds() == null) {
            return List.of();
        }
        return task.documentIds().stream()
                .filter(id -> id != null && !id.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static <T> List<T> safeList(List<T> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream().filter(java.util.Objects::nonNull).toList();
    }

    private record ValidItem(String clientKey, Map<String, Object> content, String coreKey) {
    }

    private record EventState(boolean applied, boolean removed) {
    }

    private record Auth(LoginUser user, Account account, String error) {
    }
}
