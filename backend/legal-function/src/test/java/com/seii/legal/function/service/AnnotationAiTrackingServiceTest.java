package com.seii.legal.function.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiBatch;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiEvent;
import com.seii.legal.data.entity.AiAnnotationModels.AnnotationAiSuggestion;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.AiRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.BatchItem;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.BatchResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.CreateAnnotationAiBatchCommand;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.EventResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.RecordAnnotationAiEventCommand;
import com.seii.legal.rule.identity.IdentityRule;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnnotationAiTrackingServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 10, 0);

    private final SessionRepository sessions = mock(SessionRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final IdentityRule identities = mock(IdentityRule.class);
    private final TaskRepository tasks = mock(TaskRepository.class);
    private final AiRepository ai = mock(AiRepository.class);
    private final AnnotationAiTrackingService service = new AnnotationAiTrackingService(
            sessions, accounts, identities, tasks, ai, new ObjectMapper());

    AnnotationAiTrackingServiceTest() {
        Account account = new Account("u1", "u1", "pw", "刘标注", "课程组", AccountStatus.ENABLED,
                List.of(new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION)));
        when(sessions.findByCredential("cred")).thenReturn(Optional.of(new LoginUser(
                "u1", SystemType.ANNOTATION, IdentityType.ANNOTATOR, "cred", NOW.plusHours(1))));
        when(accounts.findById("u1")).thenReturn(Optional.of(account));
        when(identities.isEnabled(account)).thenReturn(true);
        when(identities.hasRole(any(), any())).thenReturn(true);
        when(tasks.findCurrentRound(any(), any(), any())).thenReturn(Optional.empty());
        AnnotationTask task = new AnnotationTask("t1", SystemType.ANNOTATION, "任务一", "说明",
                NOW.plusDays(1), "v1", "d1", List.of("u1"), "u-arb", TaskStatus.CUTTING_PENDING,
                true, "u-mgr", NOW.minusDays(1), null, TaskWorkflow.full(), "u-arb");
        when(tasks.findById("t1")).thenReturn(Optional.of(task));
    }

    @Test
    void createBatchNormalizesActionDeduplicatesCoreKeysAndSupersedesOldBatch() {
        CreateAnnotationAiBatchCommand command = new CreateAnnotationAiBatchCommand(
                "t1", "d1", "STRUCTURED", "STRUCTURED_ANNOTATE", "p1", "gpt-4o", "pv1",
                List.of(
                        new BatchItem("ck1", Map.of(
                                "anchorStart", 0, "anchorEnd", 5, "type", "SF", "subtype", "sm")),
                        new BatchItem("ck2", Map.of(
                                "anchorStart", 0, "anchorEnd", 5, "type", "SF", "subtype", "SM")),
                        new BatchItem("ck3", Map.of("segmentId", "P2", "type", "gf")),
                        new BatchItem("ck4", Map.of("segmentId", "P3")),
                        new BatchItem("ck5", null)));

        AppResult<BatchResult> result = service.createBatch("cred", command);

        assertTrue(result.success());
        assertEquals("ELEMENT_ANNOTATE", result.data().action());
        assertNotNull(result.data().batchId());
        assertEquals(2, result.data().suggestions().size());
        assertEquals("ck1", result.data().suggestions().get(0).clientKey());
        assertEquals("EL|0:5|SM", result.data().suggestions().get(0).coreKey());
        assertEquals(0, result.data().suggestions().get(0).ordinal());
        assertEquals("ck3", result.data().suggestions().get(1).clientKey());
        assertEquals("EL|P2|GF", result.data().suggestions().get(1).coreKey());
        assertEquals(1, result.data().suggestions().get(1).ordinal());

        verify(ai).supersedeAnnotationAiBatches(
                org.mockito.ArgumentMatchers.eq("t1"),
                org.mockito.ArgumentMatchers.eq("d1"),
                org.mockito.ArgumentMatchers.eq(RoundType.STRUCTURED),
                org.mockito.ArgumentMatchers.eq("u1"),
                org.mockito.ArgumentMatchers.eq("ELEMENT_ANNOTATE"),
                any(LocalDateTime.class));
        ArgumentCaptor<AnnotationAiBatch> batchCaptor = ArgumentCaptor.forClass(AnnotationAiBatch.class);
        verify(ai).saveAnnotationAiBatch(batchCaptor.capture());
        AnnotationAiBatch batch = batchCaptor.getValue();
        assertEquals(result.data().batchId(), batch.batchId());
        assertEquals("ELEMENT_ANNOTATE", batch.action());
        assertEquals("STRUCTURED", batch.roundType());
        assertEquals(2, batch.itemCount());
        assertEquals("ACTIVE", batch.status());
        assertEquals("p1", batch.providerId());
        assertEquals("gpt-4o", batch.model());
        assertEquals("pv1", batch.promptVersion());
        assertEquals("u1", batch.accountId());
        assertEquals("ANNOTATOR", batch.identity());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AnnotationAiSuggestion>> suggestionsCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(ai).saveAnnotationAiSuggestions(suggestionsCaptor.capture());
        List<AnnotationAiSuggestion> suggestions = suggestionsCaptor.getValue();
        assertEquals(2, suggestions.size());
        assertEquals("EL|0:5|SM", suggestions.get(0).coreKey());
        assertEquals(result.data().suggestions().get(0).suggestionId(),
                suggestions.get(0).suggestionId());
        assertEquals("PENDING", suggestions.get(0).finalOutcome());
        assertFalse(suggestions.get(0).applied());
        assertFalse(suggestions.get(0).removed());
        assertTrue(suggestions.get(0).contentJson().contains("anchorStart"));
    }

    @Test
    void createBatchNormalizesCuttingAndRelationCoreKeys() {
        CreateAnnotationAiBatchCommand cutting = new CreateAnnotationAiBatchCommand(
                "t1", "d1", "CUTTING", "CUTTING_ANNOTATE", null, null, null,
                List.of(
                        new BatchItem("c1", Map.of("start", 10, "end", 25)),
                        new BatchItem("c2", Map.of("start", 5, "end", 5)),
                        new BatchItem("c3", Map.of("start", 10, "end", 25)),
                        new BatchItem("c4", Map.of("start", 0, "end", 10))));
        AppResult<BatchResult> cuttingResult = service.createBatch("cred", cutting);
        assertTrue(cuttingResult.success());
        assertEquals("CUTTING_ANNOTATE", cuttingResult.data().action());
        assertEquals(2, cuttingResult.data().suggestions().size());
        assertEquals("CUT|10:25", cuttingResult.data().suggestions().get(0).coreKey());
        assertEquals("c1", cuttingResult.data().suggestions().get(0).clientKey());
        assertEquals("CUT|0:10", cuttingResult.data().suggestions().get(1).coreKey());
        assertEquals("c4", cuttingResult.data().suggestions().get(1).clientKey());

        CreateAnnotationAiBatchCommand relation = new CreateAnnotationAiBatchCommand(
                "t1", "d1", "STRUCTURED", "RELATION_ANNOTATE", null, null, null,
                List.of(
                        new BatchItem("r1", Map.of("type", "s", "members", List.of(" p1 ", "P2"))),
                        new BatchItem("r2", Map.of("formal", "S(P1, P2)")),
                        new BatchItem("r3", Map.of("formal", "a（P3，P2）")),
                        new BatchItem("r4", Map.of("type", "J", "members", List.of("P1"))),
                        new BatchItem("r5", Map.of("type", "J", "members", List.of()))));
        AppResult<BatchResult> relationResult = service.createBatch("cred", relation);
        assertTrue(relationResult.success());
        assertEquals("RELATION_ANNOTATE", relationResult.data().action());
        assertEquals(2, relationResult.data().suggestions().size());
        assertEquals("REL|S(P1,P2)", relationResult.data().suggestions().get(0).coreKey());
        assertEquals("r1", relationResult.data().suggestions().get(0).clientKey());
        assertEquals("REL|A(P3,P2)", relationResult.data().suggestions().get(1).coreKey());
        assertEquals("r3", relationResult.data().suggestions().get(1).clientKey());
    }

    @Test
    void createBatchRejectsInvalidInputsAndNonAnnotator() {
        when(identities.hasRole(any(), any())).thenReturn(true);
        CreateAnnotationAiBatchCommand noValidItems = new CreateAnnotationAiBatchCommand(
                "t1", "d1", "CUTTING", "CUTTING_ANNOTATE", null, null, null,
                List.of(new BatchItem("bad", Map.of("start", 5, "end", 5))));
        AppResult<BatchResult> empty = service.createBatch("cred", noValidItems);
        assertFalse(empty.success());
        assertEquals("没有可记录的有效 AI 建议", empty.message());

        CreateAnnotationAiBatchCommand wrongDoc = new CreateAnnotationAiBatchCommand(
                "t1", "d9", "CUTTING", "CUTTING_ANNOTATE", null, null, null,
                List.of(new BatchItem("ok", Map.of("start", 0, "end", 2))));
        assertFalse(service.createBatch("cred", wrongDoc).success());

        CreateAnnotationAiBatchCommand wrongRound = new CreateAnnotationAiBatchCommand(
                "t1", "d1", "UNKNOWN", "CUTTING_ANNOTATE", null, null, null, List.of());
        assertEquals("无效的轮次类型", service.createBatch("cred", wrongRound).message());

        CreateAnnotationAiBatchCommand wrongAction = new CreateAnnotationAiBatchCommand(
                "t1", "d1", "CUTTING", "ARBITRATION_REASON", null, null, null, List.of());
        assertEquals("不支持的 AI 标注环节", service.createBatch("cred", wrongAction).message());

        AnnotationTask otherAnnotatorTask = new AnnotationTask("t1", SystemType.ANNOTATION,
                "任务一", "说明", NOW.plusDays(1), "v1", "d1", List.of("other"),
                "u-arb", TaskStatus.CUTTING_PENDING, true, "u-mgr", NOW.minusDays(1), null,
                TaskWorkflow.full(), "u-arb");
        when(tasks.findById("t1")).thenReturn(Optional.of(otherAnnotatorTask));
        assertEquals("只有本任务标注员可以记录 AI 建议",
                service.createBatch("cred", noValidItems).message());

        when(sessions.findByCredential("cred")).thenReturn(Optional.of(new LoginUser(
                "u1", SystemType.ANNOTATION, IdentityType.STUDENT, "cred", NOW.plusHours(1))));
        assertEquals("只有标注员可以记录 AI 建议",
                service.createBatch("cred", noValidItems).message());
        verify(ai, never()).saveAnnotationAiBatch(any());
        verify(ai, never()).saveAnnotationAiSuggestions(anyList());
    }

    @Test
    void recordAppliedEventPersistsEventAndSuggestionState() {
        stubBatchAndSuggestion(false, false, List.of());
        RecordAnnotationAiEventCommand command = new RecordAnnotationAiEventCommand(
                "b1", "s1", "applied", null, null, Map.of("source", "ui"));

        AppResult<EventResult> result = service.recordEvent("cred", command);

        assertTrue(result.success());
        assertFalse(result.data().duplicate());
        assertTrue(result.data().applied());
        assertFalse(result.data().removed());
        assertNotNull(result.data().eventId());
        ArgumentCaptor<AnnotationAiEvent> eventCaptor = ArgumentCaptor.forClass(AnnotationAiEvent.class);
        verify(ai).saveAnnotationAiEvent(eventCaptor.capture());
        AnnotationAiEvent event = eventCaptor.getValue();
        assertEquals("APPLIED", event.eventType());
        assertEquals("t1", event.taskId());
        assertEquals("d1", event.documentId());
        assertEquals("u1", event.accountId());
        assertEquals("CUTTING_ANNOTATE", event.action());
        assertTrue(event.metadataJson().contains("ui"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AnnotationAiSuggestion>> suggestionCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(ai).updateAnnotationAiSuggestionOutcomes(suggestionCaptor.capture());
        assertTrue(suggestionCaptor.getValue().get(0).applied());
        assertFalse(suggestionCaptor.getValue().get(0).removed());
    }

    @Test
    void recordAppliedEventDeduplicatesWhenAlreadyAppliedAndNotRemoved() {
        AnnotationAiEvent existing = event("ev-old", "APPLIED", NOW.minusMinutes(1));
        stubBatchAndSuggestion(true, false, List.of(existing));

        AppResult<EventResult> result = service.recordEvent("cred",
                new RecordAnnotationAiEventCommand("b1", "s1", "APPLIED", null, null, null));

        assertTrue(result.success());
        assertTrue(result.data().duplicate());
        assertEquals("ev-old", result.data().eventId());
        assertTrue(result.data().applied());
        assertFalse(result.data().removed());
        verify(ai, never()).saveAnnotationAiEvent(any());
        verify(ai, never()).updateAnnotationAiSuggestionOutcomes(anyList());
    }

    @Test
    void recordRejectedAfterAppliedMarksRemovedAndModifiedOnlySavesEvent() {
        AnnotationAiEvent appliedEvent = event("ev-applied", "APPLIED", NOW.minusMinutes(2));
        stubBatchAndSuggestion(true, false, List.of(appliedEvent));

        AppResult<EventResult> rejected = service.recordEvent("cred",
                new RecordAnnotationAiEventCommand("b1", "s1", "REJECTED",
                        null, null, Map.of("reason", "删除")));

        assertTrue(rejected.success());
        assertFalse(rejected.data().duplicate());
        assertTrue(rejected.data().applied());
        assertTrue(rejected.data().removed());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AnnotationAiSuggestion>> rejectedSuggestionCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(ai).updateAnnotationAiSuggestionOutcomes(rejectedSuggestionCaptor.capture());
        AnnotationAiSuggestion updated = rejectedSuggestionCaptor.getValue().get(0);
        assertTrue(updated.applied());
        assertTrue(updated.removed());
        ArgumentCaptor<AnnotationAiEvent> eventCaptor = ArgumentCaptor.forClass(AnnotationAiEvent.class);
        verify(ai).saveAnnotationAiEvent(eventCaptor.capture());
        assertEquals("REJECTED", eventCaptor.getValue().eventType());
        assertEquals("CUTTING_ANNOTATE", eventCaptor.getValue().action());
    }

    @Test
    void recordModifiedEventOnlySavesBeforeAfterKeys() {
        stubBatchAndSuggestion(false, false, List.of());

        AppResult<EventResult> result = service.recordEvent("cred",
                new RecordAnnotationAiEventCommand("b1", "s1", "MODIFIED",
                        "CUT|0:2", "CUT|0:3", Map.of()));

        assertTrue(result.success());
        assertFalse(result.data().duplicate());
        assertFalse(result.data().applied());
        assertFalse(result.data().removed());
        ArgumentCaptor<AnnotationAiEvent> eventCaptor = ArgumentCaptor.forClass(AnnotationAiEvent.class);
        verify(ai).saveAnnotationAiEvent(eventCaptor.capture());
        assertEquals("MODIFIED", eventCaptor.getValue().eventType());
        assertEquals("CUT|0:2", eventCaptor.getValue().beforeKey());
        assertEquals("CUT|0:3", eventCaptor.getValue().afterKey());
        verify(ai, never()).updateAnnotationAiSuggestionOutcomes(anyList());
    }

    @Test
    void recordEventRejectsInvalidEventPermissionAndMembership() {
        AnnotationAiBatch batch = batch("b1", "u1");
        AnnotationAiSuggestion suggestion = suggestion("s1", "b1", false, false);
        when(ai.findAnnotationAiBatch("b1")).thenReturn(Optional.of(batch));
        when(ai.findAnnotationAiSuggestion("s1")).thenReturn(Optional.of(suggestion));
        when(ai.findAnnotationAiEventsBySuggestion("s1")).thenReturn(List.of());

        assertEquals("不支持的事件类型", service.recordEvent("cred",
                new RecordAnnotationAiEventCommand("b1", "s1", "GENERATED", null, null, null)).message());

        when(ai.findAnnotationAiBatch("b1")).thenReturn(Optional.of(batch("b1", "other")));
        assertEquals("无权操作该 AI 建议批次", service.recordEvent("cred",
                new RecordAnnotationAiEventCommand("b1", "s1", "APPLIED", null, null, null)).message());

        when(ai.findAnnotationAiBatch("b1")).thenReturn(Optional.of(batch));
        when(ai.findAnnotationAiSuggestion("s1")).thenReturn(Optional.of(
                suggestionWithBatch("s1", "b2")));
        assertEquals("AI 建议不属于该批次", service.recordEvent("cred",
                new RecordAnnotationAiEventCommand("b1", "s1", "APPLIED", null, null, null)).message());

        when(ai.findAnnotationAiSuggestion("s1")).thenReturn(Optional.empty());
        assertEquals("AI 建议不存在", service.recordEvent("cred",
                new RecordAnnotationAiEventCommand("b1", "s1", "APPLIED", null, null, null)).message());
        verify(ai, never()).saveAnnotationAiEvent(any());
    }

    private void stubBatchAndSuggestion(
            boolean applied, boolean removed, List<AnnotationAiEvent> events) {
        AnnotationAiBatch batch = batch("b1", "u1");
        AnnotationAiSuggestion suggestion = new AnnotationAiSuggestion(
                "s1", "b1", "CUTTING_ANNOTATE", 0, "CUT|0:2", 1, "{}",
                applied, removed, "PENDING", false, null, NOW.minusHours(1), null);
        when(ai.findAnnotationAiBatch("b1")).thenReturn(Optional.of(batch));
        when(ai.findAnnotationAiSuggestion("s1")).thenReturn(Optional.of(suggestion));
        when(ai.findAnnotationAiEventsBySuggestion("s1"))
                .thenReturn(new ArrayList<>(events));
    }

    private static AnnotationAiBatch batch(String batchId, String accountId) {
        return new AnnotationAiBatch(batchId, "t1", "d1", "r1", "CUTTING", accountId,
                "ANNOTATOR", "CUTTING_ANNOTATE", null, null, null, null, 1, "ACTIVE",
                NOW.minusHours(1));
    }

    private static AnnotationAiSuggestion suggestion(
            String suggestionId, String batchId, boolean applied, boolean removed) {
        return new AnnotationAiSuggestion(suggestionId, batchId, "CUTTING_ANNOTATE", 0,
                "CUT|0:2", 1, "{}", applied, removed, "PENDING", false, null,
                NOW.minusHours(1), null);
    }

    private static AnnotationAiSuggestion suggestionWithBatch(String suggestionId, String batchId) {
        return new AnnotationAiSuggestion(suggestionId, batchId, "CUTTING_ANNOTATE", 0,
                "CUT|0:2", 1, "{}", false, false, "PENDING", false, null,
                NOW.minusHours(1), null);
    }

    private static AnnotationAiEvent event(String eventId, String type, LocalDateTime createdAt) {
        return new AnnotationAiEvent(eventId, "s1", "b1", "t1", "d1", "CUTTING",
                "u1", "CUTTING_ANNOTATE", type, null, null, null, createdAt);
    }
}
