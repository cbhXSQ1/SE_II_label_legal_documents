package com.seii.legal.function.service;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AiModels.AiConversation;
import com.seii.legal.data.entity.AiModels.AiMessage;
import com.seii.legal.data.entity.AiModels.AiPreference;
import com.seii.legal.data.entity.AiModels.AiProvider;
import com.seii.legal.data.entity.AiModels.AiWorkspaceDraft;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.repository.AiRepository;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.data.repository.TeachingRepository;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ChatRequest;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ChatResponse;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ConversationDetail;
import com.seii.legal.function.dto.ai.AiAssistantDtos.MessageView;
import com.seii.legal.function.dto.ai.AiAssistantDtos.SaveWorkspaceCommand;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ToolResultRequest;
import com.seii.legal.function.dto.ai.AiAssistantDtos.WorkspaceView;
import com.seii.legal.function.support.AiRateLimiter;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.GuideVersionRegistry;
import com.seii.legal.function.support.ai.AiGateway;
import com.seii.legal.function.support.ai.AiGateway.ChatMessage;
import com.seii.legal.function.support.ai.AiGateway.Completion;
import com.seii.legal.function.support.ai.AiGateway.ToolCall;
import com.seii.legal.function.support.ai.AiGateway.ToolSpec;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiConversationServiceTest {

    private InMemoryAiRepository repository;
    private SnapshotTransactions transactions;
    private AuthActionTemplate authTemplate;
    private AiProviderAppService providerService;
    private AiGateway gateway;
    private TaskRepository taskRepository;
    private DocumentRepository documentRepository;
    private GuideVersionRegistry guideVersionRegistry;
    private GuideDocumentService guideDocumentService;
    private AiConversationService service;
    private AuthActionTemplate.AuthContext currentContext;
    private String currentModel;
    private final Deque<Completion> completionQueue = new ArrayDeque<>();
    private RuntimeException gatewayFailure;
    private int gatewayCalls;
    private int gatewayTransactionDepth = -1;
    private String lastSessionId;
    private List<ChatMessage> lastWire = List.of();
    private List<ToolSpec> lastTools = List.of();

    @BeforeEach
    void setUp() {
        repository = new InMemoryAiRepository();
        transactions = new SnapshotTransactions(repository);
        authTemplate = mock(AuthActionTemplate.class);
        providerService = mock(AiProviderAppService.class);
        gateway = mock(AiGateway.class);
        taskRepository = mock(TaskRepository.class);
        documentRepository = mock(DocumentRepository.class);
        GuideRepository guideRepository = mock(GuideRepository.class);
        guideVersionRegistry = mock(GuideVersionRegistry.class);
        guideDocumentService = mock(GuideDocumentService.class);
        TeachingRepository teachingRepository = mock(TeachingRepository.class);
        TeachingAdminRepository teachingAdminRepository = mock(TeachingAdminRepository.class);
        when(guideVersionRegistry.find(anyString())).thenReturn(Optional.empty());
        currentModel = "test-model";
        service = new AiConversationService(
                authTemplate, repository, providerService, gateway, taskRepository, documentRepository,
                guideRepository, guideVersionRegistry, guideDocumentService, teachingRepository,
                teachingAdminRepository, new AiRateLimiter(1000, 10, 1000, 10), transactions);

        when(authTemplate.executeAuthenticated(anyString(), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Function<AuthActionTemplate.AuthContext, AppResult<?>> action = invocation.getArgument(1);
            return action.apply(currentContext);
        });
        when(providerService.resolveProvider(anyString())).thenAnswer(invocation -> {
            AiProvider provider = new AiProvider("aip_1", null, "测试供应商", "OPENCODE",
                    "https://opencode.ai/zen/go/v1", null, null, List.of(currentModel), currentModel,
                    true, false, null, "admin", LocalDateTime.now(), LocalDateTime.now());
            return new AiProviderAppService.Resolved(provider, "sk-test", currentModel);
        });
        when(gateway.complete(any(), anyString(), anyString(), anyList(), anyList())).thenAnswer(invocation -> {
            gatewayCalls++;
            gatewayTransactionDepth = transactions.depth;
            lastSessionId = invocation.getArgument(2);
            lastWire = new ArrayList<>(invocation.getArgument(3));
            lastTools = new ArrayList<>(invocation.getArgument(4));
            if (gatewayFailure != null) {
                throw gatewayFailure;
            }
            Completion queued = completionQueue.pollFirst();
            if (queued != null) {
                return queued;
            }
            return new Completion("assistant reply", null, List.of(), currentModel, null);
        });
        login("u1", IdentityType.ANNOTATOR);
    }

    private void login(String accountId, IdentityType identity) {
        LoginUser user = new LoginUser(accountId, SystemType.ANNOTATION, identity, "cred",
                LocalDateTime.now().plusHours(1));
        Account account = new Account(accountId, accountId, "pw", accountId, "法学院",
                AccountStatus.ENABLED, List.of(new Role(identity.name(), identity.name(), SystemType.ANNOTATION)));
        currentContext = new AuthActionTemplate.AuthContext(user, account, null);
    }

    private AnnotationTask seedTask(String taskId, String documentId, List<String> annotators, String guideVersion) {
        AnnotationTask task = new AnnotationTask(taskId, SystemType.ANNOTATION, "合同纠纷标注", "任务说明",
                LocalDateTime.now().plusDays(1), guideVersion, documentId, annotators, "arb",
                com.seii.legal.common.enums.TaskStatus.PUBLISHED, true, "mgr",
                LocalDateTime.now(), null);
        when(taskRepository.findById(taskId)).thenReturn(Optional.of(task));
        Document doc = mock(Document.class);
        when(documentRepository.findById(documentId)).thenReturn(Optional.of(doc));
        return task;
    }

    private AiConversation seedConversation(
            String id, String accountId, String identity, String scopeType, String scopeId) {
        LocalDateTime now = LocalDateTime.now();
        AiConversation conversation = new AiConversation(id, accountId, identity, scopeType, scopeId,
                "测试对话", now, now, now);
        repository.saveConversation(conversation);
        return conversation;
    }

    private AiMessage seedMessage(
            String conversationId, String role, String content, String action,
            String toolCallsJson, String toolCallId) {
        AiMessage message = new AiMessage("aim_" + java.util.UUID.randomUUID().toString().replace("-", ""),
                conversationId, repository.nextMessageSeq(conversationId), role, content, action,
                null, toolCallsJson, toolCallId, null, null, null, "v1", null, LocalDateTime.now());
        repository.saveMessage(message);
        return message;
    }

    @Test
    void chatCreatesSiteConversationPersistsContextAndUsesConversationIdAsSession() {
        AppResult<ChatResponse> result = service.chat("cred",
                new ChatRequest(null, "SITE", "site", null, null, "你好", null));

        assertTrue(result.success(), result.message());
        String conversationId = result.data().conversationId();
        assertNotNull(conversationId);
        assertEquals("assistant reply", result.data().assistantMessage().content());
        assertTrue(result.data().done());
        assertEquals(conversationId, lastSessionId);
        assertEquals(0, gatewayTransactionDepth, "模型调用必须在数据库事务之外");
        assertTrue(transactions.commits >= 2);

        List<AiMessage> messages = repository.findMessages(conversationId);
        assertEquals(List.of("system", "user", "assistant"),
                messages.stream().map(AiMessage::role).toList());
        assertEquals("SITE_CONTEXT", messages.get(0).action());
        assertEquals("你好", messages.get(1).content());
        assertNotNull(messages.get(1).contextManifestJson());
        assertEquals(1, messages.get(0).seq());
        assertEquals(2, messages.get(1).seq());
        assertEquals(3, messages.get(2).seq());

        assertEquals("system", lastWire.get(0).role());
        assertTrue(lastWire.get(0).content().contains("网站介绍"));
        assertTrue(lastWire.stream().anyMatch(message -> "system".equals(message.role())
                && message.content().contains("法律论证标注与教学支持系统")));
        assertTrue(lastWire.stream().anyMatch(message -> "user".equals(message.role())
                && message.content().contains("你好")));
    }

    @Test
    void chatRejectsExistingConversationFromOtherAccountOrIdentityOrMismatchedScope() {
        seedConversation("aiconv_1", "u1", "ANNOTATOR", "SITE", "site");

        login("u2", IdentityType.ANNOTATOR);
        AppResult<ChatResponse> otherAccount = service.chat("cred",
                new ChatRequest("aiconv_1", "SITE", "site", null, null, "hi", null));
        assertFalse(otherAccount.success());
        assertTrue(otherAccount.message().contains("无权访问该对话"));

        login("u1", IdentityType.ARBITER);
        AppResult<ChatResponse> otherIdentity = service.chat("cred",
                new ChatRequest("aiconv_1", "SITE", "site", null, null, "hi", null));
        assertFalse(otherIdentity.success());
        assertTrue(otherIdentity.message().contains("当前身份与对话不匹配"));

        seedTask("t1", "d1", List.of("u1"), null);
        login("u1", IdentityType.ANNOTATOR);
        AppResult<ChatResponse> mismatch = service.chat("cred",
                new ChatRequest("aiconv_1", "TASK", "t1", null, null, "hi", null));
        assertFalse(mismatch.success());
        assertTrue(mismatch.message().contains("对话与当前任务/练习不匹配"));
        assertEquals(0, gatewayCalls);
    }

    @Test
    void chatAndToolResultRevalidateScopeAccessWhenPermissionIsRevoked() {
        seedConversation("aiconv_task", "u1", "ANNOTATOR", "TASK", "t1");
        seedMessage("aiconv_task", "user", "hi", null, null, null);
        seedTask("t1", "d1", List.of("u1"), null);
        seedMessage("aiconv_task", "assistant", null, "ASSISTANT",
                "[{\"id\":\"call_1\",\"name\":\"set_ai_cutting_column\",\"arguments\":\"{}\"}]", null);

        // 收回任务访问权限（标注员列表为空）
        seedTask("t1", "d1", List.of("u_other"), null);

        AppResult<ChatResponse> chat = service.chat("cred",
                new ChatRequest("aiconv_task", "TASK", "t1", null, null, "continue", null));
        assertFalse(chat.success());
        assertTrue(chat.message().contains("无权访问该任务的 AI 助手"));

        AppResult<ChatResponse> tool = service.toolResult("cred",
                new ToolResultRequest("aiconv_task", "call_1", "set_ai_cutting_column", Map.of("ok", true)));
        assertFalse(tool.success());
        assertTrue(tool.message().contains("无权访问该任务的 AI 助手"));
        assertEquals(0, gatewayCalls);
    }

    @Test
    void chatRejectsOversizedInputsBeforeCreatingConversation() {
        AppResult<ChatResponse> longMessage = service.chat("cred",
                new ChatRequest(null, "SITE", "site", null, null, "a".repeat(8001), null));
        assertFalse(longMessage.success());
        assertTrue(longMessage.message().contains("消息内容过长"));

        AppResult<ChatResponse> longContext = service.chat("cred",
                new ChatRequest(null, "SITE", "site", null, null, "hi",
                        Map.of("text", "a".repeat(50001))));
        assertFalse(longContext.success());
        assertTrue(longContext.message().contains("页面上下文过大"));

        assertTrue(repository.conversations.isEmpty());
        assertTrue(repository.messages.isEmpty());
        assertEquals(0, gatewayCalls);
    }

    @Test
    void toolResultRejectsOversizedResultAndInvalidFields() {
        seedTask("t1", "d1", List.of("u1"), null);
        seedConversation("aiconv_t", "u1", "ANNOTATOR", "TASK", "t1");
        seedMessage("aiconv_t", "user", "hi", null, null, null);
        seedMessage("aiconv_t", "assistant", null, "ASSISTANT",
                "[{\"id\":\"call_1\",\"name\":\"set_ai_cutting_column\",\"arguments\":\"{}\"}]", null);

        AppResult<ChatResponse> oversized = service.toolResult("cred",
                new ToolResultRequest("aiconv_t", "call_1", "set_ai_cutting_column",
                        Map.of("data", "a".repeat(20001))));
        assertFalse(oversized.success());
        assertTrue(oversized.message().contains("工具结果过大"));

        AppResult<ChatResponse> missingId = service.toolResult("cred",
                new ToolResultRequest("aiconv_t", " ", "set_ai_cutting_column", Map.of("ok", true)));
        assertFalse(missingId.success());
        assertTrue(missingId.message().contains("工具调用编号无效"));

        AppResult<ChatResponse> missingName = service.toolResult("cred",
                new ToolResultRequest("aiconv_t", "call_1", " ", Map.of("ok", true)));
        assertFalse(missingName.success());
        assertTrue(missingName.message().contains("工具名称无效"));
        assertEquals(2, repository.findMessages("aiconv_t").size());
        assertEquals(0, gatewayCalls);
    }

    @Test
    void multiToolCallWaitsUntilAllToolResultsBeforeCallingModel() {
        seedTask("t1", "d1", List.of("u1"), null);
        completionQueue.add(new Completion(null, null,
                List.of(new ToolCall("call_a", "set_ai_cutting_column", "{\"segments\":[]}"),
                        new ToolCall("call_b", "set_ai_element_column", "{\"elements\":[]}")),
                currentModel, null));
        completionQueue.add(new Completion("done", null, List.of(), currentModel, null));

        AppResult<ChatResponse> start = service.chat("cred",
                new ChatRequest(null, "TASK", "t1", "CUTTING_ANNOTATE", null, "开始标注", null));
        assertTrue(start.success(), start.message());
        assertEquals(1, gatewayCalls);
        assertEquals(2, start.data().toolCalls().size());
        assertFalse(start.data().done());
        String conversationId = start.data().conversationId();
        assertEquals(0, gatewayTransactionDepth);

        AppResult<ChatResponse> first = service.toolResult("cred",
                new ToolResultRequest(conversationId, "call_a", "set_ai_cutting_column",
                        Map.of("ok", true)));
        assertTrue(first.success(), first.message());
        assertNull(first.data().assistantMessage());
        assertTrue(first.data().toolCalls().isEmpty());
        assertFalse(first.data().done());
        assertEquals(conversationId, first.data().conversationId());
        assertEquals(1, gatewayCalls, "多工具调用未全部回传前不得提前调用模型");

        AppResult<ChatResponse> duplicate = service.toolResult("cred",
                new ToolResultRequest(conversationId, "call_a", "set_ai_cutting_column",
                        Map.of("ok", true)));
        assertFalse(duplicate.success());
        assertTrue(duplicate.message().contains("已回复"));
        assertEquals(1, gatewayCalls);

        AppResult<ChatResponse> wrongName = service.toolResult("cred",
                new ToolResultRequest(conversationId, "call_b", "wrong_tool", Map.of("ok", true)));
        assertFalse(wrongName.success());
        assertTrue(wrongName.message().contains("工具名称与调用不匹配"));
        assertEquals(1, gatewayCalls);

        AppResult<ChatResponse> second = service.toolResult("cred",
                new ToolResultRequest(conversationId, "call_b", "set_ai_element_column",
                        Map.of("ok", true)));
        assertTrue(second.success(), second.message());
        assertEquals(2, gatewayCalls);
        assertNotNull(second.data().assistantMessage());
        assertEquals("done", second.data().assistantMessage().content());
        assertTrue(second.data().done());
        assertEquals(0, gatewayTransactionDepth);

        List<AiMessage> messages = repository.findMessages(conversationId);
        List<String> roles = messages.stream().map(AiMessage::role).toList();
        assertEquals(List.of("system", "user", "assistant", "tool", "tool", "assistant"), roles);
        assertEquals("call_a", messages.get(3).toolCallId());
        assertEquals("call_b", messages.get(4).toolCallId());

        // 回传给模型的 wire 必须保持 assistant(tool_calls) + 两条 tool 成对且顺序稳定
        List<String> wireRoles = lastWire.stream().map(ChatMessage::role).toList();
        int assistantIndex = wireRoles.indexOf("assistant");
        assertTrue(assistantIndex >= 0);
        assertEquals(2, lastWire.get(assistantIndex).toolCalls().size());
        assertEquals("tool", wireRoles.get(assistantIndex + 1));
        assertEquals("call_a", lastWire.get(assistantIndex + 1).toolCallId());
        assertEquals("tool", wireRoles.get(assistantIndex + 2));
        assertEquals("call_b", lastWire.get(assistantIndex + 2).toolCallId());
    }

    @Test
    void toolResultMatchesToolCallIdExactlyAndOnlyForLatestAssistant() {
        seedTask("t1", "d1", List.of("u1"), null);
        seedConversation("aiconv_1", "u1", "ANNOTATOR", "TASK", "t1");
        seedMessage("aiconv_1", "user", "hi", null, null, null);
        seedMessage("aiconv_1", "assistant", null, "ASSISTANT",
                "[{\"id\":\"call_10\",\"name\":\"set_ai_cutting_column\",\"arguments\":\"{}\"}]", null);

        AppResult<ChatResponse> substring = service.toolResult("cred",
                new ToolResultRequest("aiconv_1", "call_1", "set_ai_cutting_column", Map.of("ok", true)));
        assertFalse(substring.success());
        assertTrue(substring.message().contains("工具调用不存在或已过期"));

        // 旧 assistant 的调用在出现新的 assistant 后失效
        seedConversation("aiconv_2", "u1", "ANNOTATOR", "TASK", "t1");
        seedMessage("aiconv_2", "user", "hi", null, null, null);
        seedMessage("aiconv_2", "assistant", null, "ASSISTANT",
                "[{\"id\":\"call_x\",\"name\":\"set_ai_cutting_column\",\"arguments\":\"{}\"}]", null);
        seedMessage("aiconv_2", "tool", "{\"ok\":true}", "TOOL_RESULT", null, "call_x");
        seedMessage("aiconv_2", "assistant", "done", "ASSISTANT", null, null);

        AppResult<ChatResponse> expired = service.toolResult("cred",
                new ToolResultRequest("aiconv_2", "call_x", "set_ai_cutting_column", Map.of("ok", true)));
        assertFalse(expired.success());
        assertTrue(expired.message().contains("工具调用不存在或已过期"));
        assertEquals(0, gatewayCalls);
    }

    @Test
    void chatCompensatesNewConversationAndExistingUserMessageOnModelFailure() {
        gatewayFailure = new BusinessException("AI 模型调用失败（HTTP 500），请稍后重试");
        AppResult<ChatResponse> failedNew = service.chat("cred",
                new ChatRequest(null, "SITE", "site", null, null, "hi", null));
        assertFalse(failedNew.success());
        assertTrue(failedNew.message().contains("AI 模型调用失败"));
        assertTrue(repository.conversations.isEmpty(), "新会话模型失败后应补偿删除，避免留下孤立用户消息");
        assertTrue(repository.messages.isEmpty());
        assertEquals(1, gatewayCalls);
        assertEquals(0, gatewayTransactionDepth);

        // 已有会话：失败时只删除本次未获回复的用户消息
        seedConversation("aiconv_old", "u1", "ANNOTATOR", "SITE", "site");
        seedMessage("aiconv_old", "system", "站点介绍", "SITE_CONTEXT", null, null);
        seedMessage("aiconv_old", "user", "old", null, null, null);
        seedMessage("aiconv_old", "assistant", "old reply", "ASSISTANT", null, null);
        int before = repository.findMessages("aiconv_old").size();

        AppResult<ChatResponse> failedExisting = service.chat("cred",
                new ChatRequest("aiconv_old", "SITE", "site", null, null, "new question", null));
        assertFalse(failedExisting.success());
        assertTrue(repository.conversations.containsKey("aiconv_old"));
        assertEquals(before, repository.findMessages("aiconv_old").size());
        assertTrue(repository.findMessages("aiconv_old").stream()
                .noneMatch(message -> "new question".equals(message.content())));
        assertEquals(2, gatewayCalls);
        assertEquals(0, gatewayTransactionDepth);
    }

    @Test
    void toolResultCompensatesToolMessageOnModelFailureAndAllowsRetry() {
        seedTask("t1", "d1", List.of("u1"), null);
        seedConversation("aiconv_t", "u1", "ANNOTATOR", "TASK", "t1");
        seedMessage("aiconv_t", "user", "hi", null, null, null);
        seedMessage("aiconv_t", "assistant", null, "ASSISTANT",
                "[{\"id\":\"call_1\",\"name\":\"set_ai_cutting_column\",\"arguments\":\"{}\"}]", null);
        gatewayFailure = new BusinessException("upstream 失败");

        AppResult<ChatResponse> failed = service.toolResult("cred",
                new ToolResultRequest("aiconv_t", "call_1", "set_ai_cutting_column", Map.of("ok", true)));
        assertFalse(failed.success());
        assertTrue(repository.findMessages("aiconv_t").stream()
                .noneMatch(message -> "tool".equals(message.role())), "模型失败应补偿删除本次工具结果消息");

        gatewayFailure = null;
        completionQueue.add(new Completion("recovered", null, List.of(), currentModel, null));
        AppResult<ChatResponse> retried = service.toolResult("cred",
                new ToolResultRequest("aiconv_t", "call_1", "set_ai_cutting_column", Map.of("ok", true)));
        assertTrue(retried.success(), retried.message());
        assertEquals("recovered", retried.data().assistantMessage().content());
        assertEquals(2, gatewayCalls);
    }

    @Test
    void chatContextInjectionFailureRollsBackConversationAndUserMessage() {
        seedTask("t1", "d1", List.of("u1"), "gv");
        GuideVersion guideVersion = new GuideVersion("gv", "适用范围", LocalDateTime.now(), "u1", "ACTIVE",
                List.of(), List.of(), List.of(), null, null);
        when(guideVersionRegistry.find("gv")).thenReturn(Optional.of(guideVersion));
        when(guideDocumentService.preview(anyString(), eq("gv")))
                .thenThrow(new RuntimeException("guide preview boom"));

        AppResult<ChatResponse> result = service.chat("cred",
                new ChatRequest(null, "TASK", "t1", null, null, "hi", null));
        assertFalse(result.success());
        assertTrue(repository.conversations.isEmpty(), "上下文注入异常必须回滚新建会话");
        assertTrue(repository.messages.isEmpty());
        assertEquals(0, gatewayCalls);
        assertTrue(transactions.rollbacks >= 1);
    }

    @Test
    void historyTrimmingRespectsBudgetAndDropsOrphanOrIncompleteToolMessages() {
        currentModel = "test-8k";
        seedTask("t1", "d1", List.of("u1"), null);
        seedConversation("aiconv_long", "u1", "ANNOTATOR", "TASK", "t1");
        seedMessage("aiconv_long", "system", "指南正文" + "规".repeat(10_000), "GUIDE_CONTEXT", null, null);
        seedMessage("aiconv_long", "user", "old1 " + "x".repeat(1500), null, null, null);
        seedMessage("aiconv_long", "assistant", "reply1 " + "y".repeat(1500), "ASSISTANT", null, null);
        seedMessage("aiconv_long", "user", "old2 " + "x".repeat(1500), null, null, null);
        seedMessage("aiconv_long", "assistant", "reply2 " + "y".repeat(1500), "ASSISTANT", null, null);
        seedMessage("aiconv_long", "assistant", null, "ASSISTANT",
                "[{\"id\":\"call_ok\",\"name\":\"set_ai_cutting_column\",\"arguments\":\"{\\\"segments\\\":[]}\"}]",
                null);
        seedMessage("aiconv_long", "tool", "{\"ok\":true}", "TOOL_RESULT", null, "call_ok");
        seedMessage("aiconv_long", "assistant", "after tool", "ASSISTANT", null, null);
        seedMessage("aiconv_long", "tool", "{\"orphan\":true}", "TOOL_RESULT", null, "call_orphan");
        seedMessage("aiconv_long", "assistant", null, "ASSISTANT",
                "[{\"id\":\"call_need1\",\"name\":\"x\",\"arguments\":\"{}\"},"
                        + "{\"id\":\"call_need2\",\"name\":\"y\",\"arguments\":\"{}\"}]", null);
        seedMessage("aiconv_long", "tool", "{\"partial\":true}", "TOOL_RESULT", null, "call_need1");

        AppResult<ChatResponse> result = service.chat("cred",
                new ChatRequest("aiconv_long", "TASK", "t1", null, null, "latest question", null));
        assertTrue(result.success(), result.message());
        assertEquals(1, gatewayCalls);
        assertEquals(0, gatewayTransactionDepth);

        assertFalse(lastWire.isEmpty());
        assertEquals("system", lastWire.get(0).role());
        assertTrue(lastWire.get(0).content().contains("法律论证标注与教学支持系统"));
        long systemContextCount = lastWire.stream()
                .filter(message -> "system".equals(message.role()))
                .count();
        assertTrue(systemContextCount >= 2);
        assertTrue(lastWire.stream().anyMatch(message -> "system".equals(message.role())
                && message.content().contains("上下文过长已截断")));

        int totalChars = 0;
        for (ChatMessage message : lastWire) {
            totalChars += message.content() == null ? 0 : message.content().length();
            totalChars += message.toolCallId() == null ? 0 : message.toolCallId().length();
            if (message.toolCalls() != null) {
                for (ToolCall call : message.toolCalls()) {
                    totalChars += call.arguments() == null ? 0 : call.arguments().length();
                }
            }
        }
        assertTrue(totalChars <= 7680, "上下文应受 8k 模型预算约束，实际字符=" + totalChars);

        assertTrue(lastWire.stream().noneMatch(message -> "tool".equals(message.role())
                && ("call_orphan".equals(message.toolCallId()) || "call_need1".equals(message.toolCallId()))));
        assertTrue(lastWire.stream().noneMatch(message -> message.toolCalls() != null
                && message.toolCalls().stream().anyMatch(call -> "call_need1".equals(call.id()))));

        int okIndex = -1;
        for (int i = 0; i < lastWire.size(); i++) {
            ChatMessage message = lastWire.get(i);
            if (message.toolCalls() != null && message.toolCalls().stream()
                    .anyMatch(call -> "call_ok".equals(call.id()))) {
                okIndex = i;
                break;
            }
        }
        assertTrue(okIndex >= 0, "完整的工具调用对应尽量保留在最近历史中");
        assertEquals("tool", lastWire.get(okIndex + 1).role());
        assertEquals("call_ok", lastWire.get(okIndex + 1).toolCallId());

        ChatMessage last = lastWire.get(lastWire.size() - 1);
        assertEquals("user", last.role());
        assertTrue(last.content().contains("latest question"));

        assertEquals(8192, AiConversationService.estimateContextWindow("test-8k"));
        assertEquals(131072, AiConversationService.estimateContextWindow("model-128k"));
        assertEquals(65536, AiConversationService.estimateContextWindow("deepseek-v4.1-flash"));
    }

    @Test
    void workspaceValidatesTaskDocumentAccessJsonAndSize() {
        seedTask("t1", "d1", List.of("u1"), null);
        login("u1", IdentityType.ANNOTATOR);

        AppResult<WorkspaceView> saved = service.saveWorkspace("cred",
                new SaveWorkspaceCommand("t1", "d1", "structured", "{\"elements\":[]}"));
        assertTrue(saved.success(), saved.message());
        assertEquals("{\"elements\":[]}", saved.data().contentJson());
        AppResult<WorkspaceView> loaded = service.workspace("cred", "t1", "d1", "STRUCTURED");
        assertTrue(loaded.success());
        assertEquals("{\"elements\":[]}", loaded.data().contentJson());

        AppResult<WorkspaceView> invalidJson = service.saveWorkspace("cred",
                new SaveWorkspaceCommand("t1", "d1", "STRUCTURED", "{bad"));
        assertFalse(invalidJson.success());
        assertTrue(invalidJson.message().contains("合法 JSON"));

        AppResult<WorkspaceView> oversized = service.saveWorkspace("cred",
                new SaveWorkspaceCommand("t1", "d1", "STRUCTURED",
                        "{\"x\":\"" + "a".repeat(200 * 1024) + "\"}"));
        assertFalse(oversized.success());
        assertTrue(oversized.message().contains("200KB"));

        AppResult<WorkspaceView> badRound = service.saveWorkspace("cred",
                new SaveWorkspaceCommand("t1", "d1", "../bad", "{}"));
        assertFalse(badRound.success());

        AppResult<WorkspaceView> missingTask = service.saveWorkspace("cred",
                new SaveWorkspaceCommand("nope", "d1", "STRUCTURED", "{}"));
        assertFalse(missingTask.success());
        assertTrue(missingTask.message().contains("任务不存在"));

        seedTask("t1", "d1", List.of("u1"), null);
        when(documentRepository.findById("d2")).thenReturn(Optional.of(mock(Document.class)));
        AppResult<WorkspaceView> wrongDocument = service.saveWorkspace("cred",
                new SaveWorkspaceCommand("t1", "d2", "STRUCTURED", "{}"));
        assertFalse(wrongDocument.success());
        assertTrue(wrongDocument.message().contains("文书不属于该任务"));

        login("u2", IdentityType.ANNOTATOR);
        AppResult<WorkspaceView> deniedSave = service.saveWorkspace("cred",
                new SaveWorkspaceCommand("t1", "d1", "STRUCTURED", "{}"));
        assertFalse(deniedSave.success());
        assertTrue(deniedSave.message().contains("无权访问"));
        AppResult<WorkspaceView> deniedGet = service.workspace("cred", "t1", "d1", "STRUCTURED");
        assertFalse(deniedGet.success());
    }

    @Test
    void deleteConversationOnlyAllowsOwner() {
        seedConversation("aiconv_del", "u1", "ANNOTATOR", "SITE", "site");
        seedMessage("aiconv_del", "user", "hi", null, null, null);

        login("u2", IdentityType.ANNOTATOR);
        AppResult<Void> denied = service.deleteConversation("cred", "aiconv_del");
        assertFalse(denied.success());
        assertTrue(repository.conversations.containsKey("aiconv_del"));

        login("u1", IdentityType.ANNOTATOR);
        AppResult<Void> deleted = service.deleteConversation("cred", "aiconv_del");
        assertTrue(deleted.success(), deleted.message());
        assertFalse(repository.conversations.containsKey("aiconv_del"));
        assertTrue(repository.messages.isEmpty());
    }

    @Test
    void conversationDetailAndExportHideToolCallsAndInternalMessages() {
        seedConversation("aiconv_clean", "u1", "ANNOTATOR", "SITE", "site");
        seedMessage("aiconv_clean", "user", "帮我起草", null, null, null);
        seedMessage("aiconv_clean", "assistant", null, "ASSISTANT",
                "[{\"id\":\"call_1\",\"name\":\"fill_decision_draft\",\"arguments\":\"{}\"}]", null);
        seedMessage("aiconv_clean", "tool", "{\"ok\":true}", "TOOL_RESULT", null, "call_1");
        seedMessage("aiconv_clean", "assistant", "已为你生成裁定理由草稿，请核对后保存。", "ASSISTANT", null, null);

        seedConversation("aiconv_clean_action", "u1", "ANNOTATOR", "TASK", "t1");
        seedMessage("aiconv_clean_action", "user", "内部指令：调用 set_ai_element_column 工具", "ELEMENT_ANNOTATE", null, null);
        seedMessage("aiconv_clean_action", "assistant", "已完成要素标注建议。", "ASSISTANT", null, null);

        AppResult<ConversationDetail> detail = service.detail("cred", "aiconv_clean");
        assertTrue(detail.success(), detail.message());
        List<MessageView> messages = detail.data().messages();
        assertEquals(2, messages.size());
        assertEquals("user", messages.get(0).role());
        assertEquals("assistant", messages.get(1).role());
        assertEquals("已为你生成裁定理由草稿，请核对后保存。", messages.get(1).content());
        assertTrue(messages.get(1).toolCalls().isEmpty());
        assertNull(messages.get(1).toolCallId());
        assertTrue(messages.stream().noneMatch(message -> "tool".equals(message.role())));

        AppResult<ConversationDetail> actionDetail = service.detail("cred", "aiconv_clean_action");
        assertTrue(actionDetail.success(), actionDetail.message());
        assertEquals(2, actionDetail.data().messages().size());
        assertEquals("要素 AI 标注", actionDetail.data().messages().get(0).content());
        assertFalse(actionDetail.data().messages().get(0).content().contains("set_ai_element_column"));

        AppResult<Map<String, Object>> exported = service.exportConversation("cred", "aiconv_clean");
        assertTrue(exported.success(), exported.message());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> exportMessages = (List<Map<String, Object>>) exported.data().get("messages");
        assertEquals(2, exportMessages.size());
        assertTrue(exportMessages.stream().noneMatch(item -> "tool".equals(item.get("role"))));
        assertTrue(exportMessages.stream().noneMatch(item -> item.containsKey("toolCalls") || item.containsKey("toolCallId")));
    }

    /** 事务记录/快照替身：用于验证模型调用在事务外以及回滚补偿行为。 */
    private static final class SnapshotTransactions implements TransactionOperations {
        private final InMemoryAiRepository repository;
        int depth;
        int commits;
        int rollbacks;

        SnapshotTransactions(InMemoryAiRepository repository) {
            this.repository = repository;
        }

        @Override
        public <T> T execute(TransactionCallback<T> action) {
            Map<String, AiConversation> conversations = new LinkedHashMap<>(repository.conversations);
            List<AiMessage> messages = new ArrayList<>(repository.messages);
            Map<String, AiWorkspaceDraft> workspaces = new LinkedHashMap<>(repository.workspaces);
            depth++;
            try {
                T result = action.doInTransaction(new org.springframework.transaction.support.SimpleTransactionStatus());
                depth--;
                commits++;
                return result;
            } catch (RuntimeException exception) {
                depth--;
                rollbacks++;
                repository.conversations.clear();
                repository.conversations.putAll(conversations);
                repository.messages.clear();
                repository.messages.addAll(messages);
                repository.workspaces.clear();
                repository.workspaces.putAll(workspaces);
                throw exception;
            }
        }
    }

    private static final class InMemoryAiRepository implements AiRepository {
        final Map<String, AiConversation> conversations = new LinkedHashMap<>();
        final List<AiMessage> messages = new ArrayList<>();
        final Map<String, AiWorkspaceDraft> workspaces = new LinkedHashMap<>();

        @Override
        public List<AiProvider> findProviders(String accountId) {
            return List.of();
        }

        @Override
        public Optional<AiProvider> findProvider(String providerId) {
            return Optional.empty();
        }

        @Override
        public Optional<AiProvider> findGlobalDefaultProvider() {
            return Optional.empty();
        }

        @Override
        public Optional<AiPreference> findPreference(String accountId) {
            return Optional.empty();
        }

        @Override
        public void savePreference(AiPreference preference) {
        }

        @Override
        public void clearPreference(String accountId) {
        }

        @Override
        public String saveProvider(AiProvider provider) {
            return provider.providerId();
        }

        @Override
        public void updateProvider(AiProvider provider) {
        }

        @Override
        public boolean deleteProvider(String providerId) {
            return false;
        }

        @Override
        public void clearGlobalDefault(String exceptProviderId) {
        }

        @Override
        public PageResult<AiConversation> findConversations(
                String accountId, String identity, String scopeType, String scopeId, int page, int size) {
            List<AiConversation> values = conversations.values().stream()
                    .filter(item -> accountId.equals(item.accountId()))
                    .toList();
            return new PageResult<>(values, values.size(), page, size);
        }

        @Override
        public Optional<AiConversation> findConversation(String conversationId) {
            return Optional.ofNullable(conversations.get(conversationId));
        }

        @Override
        public void saveConversation(AiConversation conversation) {
            conversations.put(conversation.conversationId(), conversation);
        }

        @Override
        public void touchConversation(String conversationId, LocalDateTime at) {
            AiConversation old = conversations.get(conversationId);
            if (old != null) {
                conversations.put(conversationId, new AiConversation(
                        old.conversationId(), old.accountId(), old.identity(), old.scopeType(), old.scopeId(),
                        old.title(), old.createdAt(), at, at));
            }
        }

        @Override
        public void deleteConversation(String conversationId) {
            conversations.remove(conversationId);
            messages.removeIf(message -> conversationId.equals(message.conversationId()));
        }

        @Override
        public List<AiMessage> findMessages(String conversationId) {
            return messages.stream()
                    .filter(message -> conversationId.equals(message.conversationId()))
                    .sorted((left, right) -> Integer.compare(left.seq(), right.seq()))
                    .toList();
        }

        @Override
        public int countChatMessages(String conversationId) {
            return (int) findMessages(conversationId).stream()
                    .filter(message -> !"system".equals(message.role()))
                    .count();
        }

        @Override
        public Optional<String> lastMessagePreview(String conversationId) {
            List<AiMessage> list = findMessages(conversationId);
            for (int i = list.size() - 1; i >= 0; i--) {
                if ("user".equals(list.get(i).role()) || "assistant".equals(list.get(i).role())) {
                    return Optional.ofNullable(list.get(i).content());
                }
            }
            return Optional.empty();
        }

        @Override
        public int nextMessageSeq(String conversationId) {
            return findMessages(conversationId).stream()
                    .mapToInt(AiMessage::seq)
                    .max()
                    .orElse(0) + 1;
        }

        @Override
        public void saveMessage(AiMessage message) {
            messages.add(message);
        }

        @Override
        public void deleteMessage(String conversationId, String messageId) {
            messages.removeIf(message -> conversationId.equals(message.conversationId())
                    && messageId.equals(message.messageId()));
        }

        @Override
        public Optional<AiWorkspaceDraft> findWorkspace(
                String accountId, String identity, String taskId, String documentId, String roundType) {
            return Optional.ofNullable(workspaces.get(workspaceKey(accountId, identity, taskId, documentId, roundType)));
        }

        @Override
        public void saveWorkspace(AiWorkspaceDraft draft) {
            workspaces.put(workspaceKey(draft.accountId(), draft.identity(), draft.taskId(),
                    draft.documentId(), draft.roundType()), draft);
        }

        private static String workspaceKey(
                String accountId, String identity, String taskId, String documentId, String roundType) {
            return accountId + "|" + identity + "|" + taskId + "|" + documentId + "|" + roundType;
        }
    }
}
