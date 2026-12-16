package com.seii.legal.function.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.service.AiConversationService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiConversationControllerTest {

    @Test
    void exportSerializesLocalDateTimeWithConfiguredObjectMapper() {
        AiConversationService service = mock(AiConversationService.class);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("schemaVersion", 1);
        data.put("exportedAt", "2026-12-16 10:00:00");
        Map<String, Object> conversation = new LinkedHashMap<>();
        conversation.put("conversationId", "aiconv_1");
        conversation.put("updatedAt", LocalDateTime.of(2026, 12, 16, 10, 0, 0));
        data.put("conversation", conversation);
        when(service.exportConversation("cred", "aiconv_1")).thenReturn(AppResult.ok(data));

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        AiConversationController controller = new AiConversationController(service, mapper);

        ResponseEntity<byte[]> response = controller.export("cred", "aiconv_1");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_JSON, response.getHeaders().getContentType());
        assertNotNull(response.getBody());
        String body = new String(response.getBody(), StandardCharsets.UTF_8);
        assertTrue(body.contains("aiconv_1"));
        assertTrue(body.contains("2026-12-16"));
    }

    @Test
    void exportSerializationFailureLogsAndReturnsReasonableJsonError() {
        AiConversationService service = mock(AiConversationService.class);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("createdAt", LocalDateTime.of(2026, 12, 16, 10, 0, 0));
        when(service.exportConversation("cred", "aiconv_1")).thenReturn(AppResult.ok(data));

        // 未注册 JavaTimeModule 的 mapper 模拟序列化异常路径
        AiConversationController controller = new AiConversationController(service, new ObjectMapper());

        ResponseEntity<byte[]> response = controller.export("cred", "aiconv_1");

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_JSON, response.getHeaders().getContentType());
        assertNotNull(response.getBody());
        String body = new String(response.getBody(), StandardCharsets.UTF_8);
        assertTrue(body.contains("\"success\":false"));
        assertTrue(body.contains("对话导出失败"));
    }

    @Test
    void exportReturnsNotFoundWhenServiceRejectsConversation() {
        AiConversationService service = mock(AiConversationService.class);
        when(service.exportConversation("cred", "aiconv_missing"))
                .thenReturn(AppResult.fail("对话不存在或无权访问"));
        AiConversationController controller = new AiConversationController(service, new ObjectMapper());

        ResponseEntity<byte[]> response = controller.export("cred", "aiconv_missing");

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}
