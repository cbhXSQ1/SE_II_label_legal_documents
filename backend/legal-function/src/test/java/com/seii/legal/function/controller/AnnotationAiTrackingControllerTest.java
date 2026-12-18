package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.BatchResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.CreateAnnotationAiBatchCommand;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.EventResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.RecordAnnotationAiEventCommand;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.SuggestionItem;
import com.seii.legal.function.service.AnnotationAiTrackingService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AnnotationAiTrackingControllerTest {

    private final AnnotationAiTrackingService service = mock(AnnotationAiTrackingService.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new AnnotationAiTrackingController(service))
            .build();

    @Test
    void createBatchRoutePassesAuthorizationAndParsesBody() throws Exception {
        when(service.createBatch(eq("Bearer token"), any())).thenReturn(AppResult.ok(
                new BatchResult("b1", "ELEMENT_ANNOTATE", List.of(
                        new SuggestionItem("s1", "ck1", "EL|P1|SF", 0)))));

        mockMvc.perform(post("/app/ai/annotation-batches")
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "taskId": "t1",
                                  "documentId": "d1",
                                  "roundType": "STRUCTURED",
                                  "action": "STRUCTURED_ANNOTATE",
                                  "providerId": "p1",
                                  "model": "gpt-4o",
                                  "promptVersion": "pv1",
                                  "items": [
                                    {"clientKey": "ck1", "content": {"segmentId": "P1", "type": "SF"}}
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.batchId").value("b1"))
                .andExpect(jsonPath("$.data.action").value("ELEMENT_ANNOTATE"))
                .andExpect(jsonPath("$.data.suggestions[0].clientKey").value("ck1"))
                .andExpect(jsonPath("$.data.suggestions[0].coreKey").value("EL|P1|SF"));

        ArgumentCaptor<CreateAnnotationAiBatchCommand> captor =
                ArgumentCaptor.forClass(CreateAnnotationAiBatchCommand.class);
        verify(service).createBatch(eq("Bearer token"), captor.capture());
        CreateAnnotationAiBatchCommand command = captor.getValue();
        assertEquals("t1", command.taskId());
        assertEquals("d1", command.documentId());
        assertEquals("STRUCTURED", command.roundType());
        assertEquals("STRUCTURED_ANNOTATE", command.action());
        assertEquals("p1", command.providerId());
        assertEquals("gpt-4o", command.model());
        assertEquals("pv1", command.promptVersion());
        assertEquals(1, command.items().size());
        assertEquals("ck1", command.items().get(0).clientKey());
        assertEquals("P1", command.items().get(0).content().get("segmentId"));
    }

    @Test
    void createBatchRouteReturnsFailureMessageWithoutThrowing() throws Exception {
        when(service.createBatch(eq("Bearer token"), any()))
                .thenReturn(AppResult.fail("只有标注员可以记录 AI 建议"));

        mockMvc.perform(post("/app/ai/annotation-batches")
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"t1\",\"documentId\":\"d1\","
                                + "\"roundType\":\"CUTTING\",\"action\":\"CUTTING_ANNOTATE\","
                                + "\"items\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("只有标注员可以记录 AI 建议"));
    }

    @Test
    void createBatchRouteHandlesMissingBodyAsNullCommand() throws Exception {
        when(service.createBatch("Bearer token", null)).thenReturn(AppResult.fail("请求不能为空"));

        mockMvc.perform(post("/app/ai/annotation-batches")
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("请求不能为空"));

        verify(service).createBatch("Bearer token", null);
    }

    @Test
    void recordEventRoutePassesAuthorizationAndParsesBody() throws Exception {
        when(service.recordEvent(eq("Bearer token"), any())).thenReturn(AppResult.ok(
                new EventResult("e1", false, "s1", "APPLIED", true, false)));

        mockMvc.perform(post("/app/ai/annotation-events")
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "b1",
                                  "suggestionId": "s1",
                                  "eventType": "APPLIED",
                                  "beforeKey": "CUT|0:2",
                                  "afterKey": "CUT|0:3",
                                  "metadata": {"source": "ui"}
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.eventId").value("e1"))
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.applied").value(true));

        ArgumentCaptor<RecordAnnotationAiEventCommand> captor =
                ArgumentCaptor.forClass(RecordAnnotationAiEventCommand.class);
        verify(service).recordEvent(eq("Bearer token"), captor.capture());
        RecordAnnotationAiEventCommand command = captor.getValue();
        assertEquals("b1", command.batchId());
        assertEquals("s1", command.suggestionId());
        assertEquals("APPLIED", command.eventType());
        assertEquals("CUT|0:2", command.beforeKey());
        assertEquals("CUT|0:3", command.afterKey());
        assertEquals("ui", command.metadata().get("source"));
    }

    @Test
    void recordEventRouteReturnsFailureMessageWithoutThrowing() throws Exception {
        when(service.recordEvent(eq("Bearer token"), any()))
                .thenReturn(AppResult.fail("AI 建议批次不存在"));

        mockMvc.perform(post("/app/ai/annotation-events")
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchId\":\"missing\",\"suggestionId\":\"s1\","
                                + "\"eventType\":\"APPLIED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("AI 建议批次不存在"));
    }
}
