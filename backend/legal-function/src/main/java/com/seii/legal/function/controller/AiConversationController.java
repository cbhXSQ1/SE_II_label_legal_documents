package com.seii.legal.function.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ChatRequest;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ChatResponse;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ConversationDetail;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ConversationSummary;
import com.seii.legal.function.dto.ai.AiAssistantDtos.SaveWorkspaceCommand;
import com.seii.legal.function.dto.ai.AiAssistantDtos.StudentReviewPolicy;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ToolResultRequest;
import com.seii.legal.function.dto.ai.AiAssistantDtos.WorkspaceView;
import com.seii.legal.function.service.AiConversationService;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/ai")
public class AiConversationController {
    private static final Logger log = LoggerFactory.getLogger(AiConversationController.class);
    private static final byte[] EXPORT_ERROR_BODY =
            "{\"success\":false,\"message\":\"对话导出失败，请稍后重试\",\"data\":null,\"allowedActions\":[]}"
                    .getBytes(StandardCharsets.UTF_8);

    private final AiConversationService conversationService;
    private final ObjectMapper objectMapper;

    public AiConversationController(AiConversationService conversationService, ObjectMapper objectMapper) {
        this.conversationService = conversationService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/chat")
    public AppResult<ChatResponse> chat(
            @RequestHeader("Authorization") String credential,
            @RequestBody ChatRequest request) {
        return conversationService.chat(credential, request);
    }

    @PostMapping("/chat/tool-result")
    public AppResult<ChatResponse> toolResult(
            @RequestHeader("Authorization") String credential,
            @RequestBody ToolResultRequest request) {
        return conversationService.toolResult(credential, request);
    }

    @GetMapping("/conversations")
    public AppResult<PageResult<ConversationSummary>> conversations(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String identity,
            @RequestParam(required = false) String scopeType,
            @RequestParam(required = false) String scopeId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return conversationService.listConversations(credential, identity, scopeType, scopeId, page, size);
    }

    @GetMapping("/conversations/{conversationId}")
    public AppResult<ConversationDetail> detail(
            @RequestHeader("Authorization") String credential,
            @PathVariable String conversationId) {
        return conversationService.detail(credential, conversationId);
    }

    @DeleteMapping("/conversations/{conversationId}")
    public AppResult<Void> delete(
            @RequestHeader("Authorization") String credential,
            @PathVariable String conversationId) {
        return conversationService.deleteConversation(credential, conversationId);
    }

    @GetMapping("/conversations/{conversationId}/export")
    public ResponseEntity<byte[]> export(
            @RequestHeader("Authorization") String credential,
            @PathVariable String conversationId) {
        AppResult<Map<String, Object>> result = conversationService.exportConversation(credential, conversationId);
        if (!result.success() || result.data() == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        try {
            byte[] bytes = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(result.data()).getBytes(StandardCharsets.UTF_8);
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                            .filename("ai-conversation-" + conversationId + ".json", StandardCharsets.UTF_8)
                            .build().toString())
                    .header("X-Content-Type-Options", "nosniff")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(bytes);
        } catch (Exception exception) {
            log.error("导出 AI 对话失败 conversationId={}", conversationId, exception);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(EXPORT_ERROR_BODY);
        }
    }

    @GetMapping("/workspace")
    public AppResult<WorkspaceView> workspace(
            @RequestHeader("Authorization") String credential,
            @RequestParam String taskId,
            @RequestParam String documentId,
            @RequestParam String roundType) {
        return conversationService.workspace(credential, taskId, documentId, roundType);
    }

    @PostMapping("/workspace")
    public AppResult<WorkspaceView> saveWorkspace(
            @RequestHeader("Authorization") String credential,
            @RequestBody SaveWorkspaceCommand command) {
        return conversationService.saveWorkspace(credential, command);
    }

    @GetMapping("/exercise-policy")
    public AppResult<StudentReviewPolicy> exercisePolicy(
            @RequestHeader("Authorization") String credential,
            @RequestParam String exerciseId) {
        return conversationService.exercisePolicy(credential, exerciseId);
    }
}
