package com.seii.legal.function.support;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskPhase;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.DiagramReview;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.data.repository.AdjudicationRepository;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.TaskRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TaskStateResolverTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 16, 10, 0);

    private final TaskRepository taskRepository = mock(TaskRepository.class);
    private final AnnotationRepository annotationRepository = mock(AnnotationRepository.class);
    private final AdjudicationRepository adjudicationRepository = mock(AdjudicationRepository.class);
    private final RoundPolicy roundPolicy = new RoundPolicy();
    private final TaskStateResolver resolver = new TaskStateResolver(
            taskRepository, annotationRepository, adjudicationRepository, roundPolicy);

    @BeforeEach
    void defaults() {
        when(taskRepository.findCurrentRound(anyString(), anyString(), nullable(RoundType.class)))
                .thenReturn(Optional.empty());
        when(taskRepository.findRounds(anyString(), anyString())).thenReturn(List.of());
        when(taskRepository.isRoundSubmitted(anyString())).thenReturn(false);
        when(annotationRepository.findSubmissionsByRound(anyString(), nullable(String.class)))
                .thenReturn(List.of());
        when(adjudicationRepository.findDiagramReviews(anyString(), nullable(String.class)))
                .thenReturn(List.of());
    }

    @Test
    void directStructuredPublishedFallsBackToStructuredAnnotating() {
        AnnotationTask task = task(TaskStatus.PUBLISHED,
                TaskWorkflow.preset(TaskWorkflow.DIRECT_STRUCTURED, true));

        TaskStateSnapshot state = resolver.resolve(task);

        assertEquals(TaskPhase.STRUCTURED_ANNOTATING, state.phase());
        assertEquals("结构化标注中", state.phaseLabel());
        assertFalse(state.annotatorsSubmitted());
        assertFalse(state.roundSubmitted());
        assertFalse(state.pendingArbitration());
        assertFalse(state.pendingDiagramReview());
        assertFalse(state.pendingFinalConfirm());
        assertFalse(state.returned());
        assertFalse(state.reopened());
    }

    @Test
    void structuredAllSubmittedIsStructuredArbitrating() {
        AnnotationTask task = task(TaskStatus.STRUCTURED_PENDING, TaskWorkflow.full());
        openRound("r1", RoundType.STRUCTURED);
        annotations("r1", RoundType.STRUCTURED, active("s1", "a1"), active("s2", "a2"));

        TaskStateSnapshot state = resolver.resolve(task);

        assertEquals(TaskPhase.STRUCTURED_ARBITRATING, state.phase());
        assertEquals("结构化待裁定", state.phaseLabel());
        assertTrue(state.annotatorsSubmitted());
        assertFalse(state.roundSubmitted());
        assertTrue(state.pendingArbitration());
        assertFalse(state.pendingDiagramReview());
        assertFalse(state.pendingFinalConfirm());
    }

    @Test
    void cuttingAllSubmittedIsCuttingArbitrating() {
        AnnotationTask task = task(TaskStatus.CUTTING_PENDING, TaskWorkflow.full());
        openRound("r1", RoundType.CUTTING);
        annotations("r1", RoundType.CUTTING, active("s1", "a1"), active("s2", "a2"));

        TaskStateSnapshot state = resolver.resolve(task);

        assertEquals(TaskPhase.CUTTING_ARBITRATING, state.phase());
        assertEquals("切分待裁定", state.phaseLabel());
        assertTrue(state.pendingArbitration());
    }

    @Test
    void structuredRoundSubmittedWithoutReviewIsDiagramReviewPending() {
        AnnotationTask task = task(TaskStatus.STRUCTURED_PENDING, TaskWorkflow.full());
        openRound("r1", RoundType.STRUCTURED);
        annotations("r1", RoundType.STRUCTURED, active("s1", "a1"), active("s2", "a2"));
        when(taskRepository.isRoundSubmitted("r1")).thenReturn(true);

        TaskStateSnapshot state = resolver.resolve(task);

        assertEquals(TaskPhase.DIAGRAM_REVIEW_PENDING, state.phase());
        assertEquals("待图示审查", state.phaseLabel());
        assertTrue(state.annotatorsSubmitted());
        assertTrue(state.roundSubmitted());
        assertFalse(state.pendingArbitration());
        assertTrue(state.pendingDiagramReview());
        assertFalse(state.pendingFinalConfirm());
    }

    @Test
    void structuredReviewPassedIsFinalConfirmPending() {
        AnnotationTask task = task(TaskStatus.STRUCTURED_PENDING, TaskWorkflow.full());
        openRound("r1", RoundType.STRUCTURED);
        annotations("r1", RoundType.STRUCTURED, active("s1", "a1"), active("s2", "a2"));
        when(taskRepository.isRoundSubmitted("r1")).thenReturn(true);
        when(adjudicationRepository.findDiagramReviews("t1", "d1")).thenReturn(List.of(
                review("rv1", "通过", List.of(), "r1", NOW.minusHours(1))));

        TaskStateSnapshot state = resolver.resolve(task);

        assertEquals(TaskPhase.FINAL_CONFIRM_PENDING, state.phase());
        assertEquals("待最终确认", state.phaseLabel());
        assertTrue(state.pendingFinalConfirm());
        assertFalse(state.pendingDiagramReview());
    }

    @Test
    void latestDiagramReviewResultWinsAndRoundScoped() {
        AnnotationTask task = task(TaskStatus.STRUCTURED_PENDING, TaskWorkflow.full());
        openRound("r1", RoundType.STRUCTURED);
        annotations("r1", RoundType.STRUCTURED, active("s1", "a1"), active("s2", "a2"));
        when(taskRepository.isRoundSubmitted("r1")).thenReturn(true);
        when(adjudicationRepository.findDiagramReviews("t1", "d1")).thenReturn(List.of(
                review("rv-old-pass", "通过", List.of(), "r1", NOW.minusHours(2)),
                review("rv-other-round", "通过", List.of(), "r0", NOW),
                review("rv-latest-fail", "不通过", List.of("符号错误"), "r1", NOW.minusHours(1))));

        TaskStateSnapshot state = resolver.resolve(task);

        assertEquals(TaskPhase.DIAGRAM_REVIEW_PENDING, state.phase());
        assertTrue(state.pendingDiagramReview());
    }

    @Test
    void structuredWithoutDiagramReviewRequirementGoesFinalConfirm() {
        AnnotationTask task = task(TaskStatus.STRUCTURED_PENDING,
                TaskWorkflow.preset(TaskWorkflow.LIGHT, false));
        openRound("r1", RoundType.STRUCTURED);
        annotations("r1", RoundType.STRUCTURED, active("s1", "a1"), active("s2", "a2"));
        when(taskRepository.isRoundSubmitted("r1")).thenReturn(true);

        TaskStateSnapshot state = resolver.resolve(task);

        assertEquals(TaskPhase.FINAL_CONFIRM_PENDING, state.phase());
        assertTrue(state.pendingFinalConfirm());
        assertFalse(state.pendingDiagramReview());
    }

    @Test
    void returnedSubmissionMarksReturnedAndStructuredAnnotating() {
        AnnotationTask task = task(TaskStatus.STRUCTURED_PENDING, TaskWorkflow.full());
        openRound("r1", RoundType.STRUCTURED);
        annotations("r1", RoundType.STRUCTURED,
                active("s1", "a1"),
                returned("s2", "a2", NOW.plusMinutes(1), "图示有误"));
        // 兼容“本轮已提交裁定后其中一位标注员被退回/未重交”的状态。
        when(taskRepository.isRoundSubmitted("r1")).thenReturn(true);

        TaskStateSnapshot state = resolver.resolve(task);

        assertEquals(TaskPhase.STRUCTURED_ANNOTATING, state.phase());
        assertEquals("标注已退回待重交", state.phaseLabel());
        assertTrue(state.returned());
        assertFalse(state.annotatorsSubmitted());
        assertTrue(state.roundSubmitted());
        assertFalse(state.pendingArbitration());
    }

    @Test
    void cuttingReturnedUsesReturnedLabelAndReopenedUsesReopenLabel() {
        AnnotationTask returnedTask = task(TaskStatus.REOPENED, TaskWorkflow.full());
        openRound("r1", RoundType.CUTTING);
        annotations("r1", RoundType.CUTTING,
                returned("s1", "a1", NOW, "切分有误"),
                returned("s2", "a2", NOW, "切分有误"));

        TaskStateSnapshot returnedState = resolver.resolve(returnedTask);
        assertEquals(TaskPhase.CUTTING_ANNOTATING, returnedState.phase());
        assertEquals("切分已退回待重交", returnedState.phaseLabel());
        assertTrue(returnedState.returned());
        assertTrue(returnedState.reopened());

        annotations("r1", RoundType.CUTTING, active("s1", "a1"));
        TaskStateSnapshot reopenedState = resolver.resolve(returnedTask);
        assertEquals(TaskPhase.CUTTING_ANNOTATING, reopenedState.phase());
        assertEquals("切分标注中（重开）", reopenedState.phaseLabel());
        assertFalse(reopenedState.returned());
        assertTrue(reopenedState.reopened());
    }

    @Test
    void terminalStatusesShortCircuitAndEmptyRoundsDoNotThrow() {
        assertEquals(TaskPhase.DRAFT, resolver.resolve(task(TaskStatus.DRAFT, TaskWorkflow.full())).phase());
        assertEquals(TaskPhase.WITHDRAWN,
                resolver.resolve(task(TaskStatus.WITHDRAWN, TaskWorkflow.full())).phase());
        assertEquals(TaskPhase.CONFIRMED,
                resolver.resolve(task(TaskStatus.CONFIRMED, TaskWorkflow.full())).phase());
        TaskStateSnapshot published = resolver.resolve(task(TaskStatus.PUBLISHED, TaskWorkflow.full()));
        assertEquals(TaskPhase.CUTTING_ANNOTATING, published.phase());
        assertEquals("切分标注中", published.phaseLabel());
        assertFalse(published.pendingArbitration());
    }

    private void openRound(String roundId, RoundType type) {
        TaskRound round = new TaskRound(roundId, "t1", "d1", type, 1, "OPEN", NOW, null);
        when(taskRepository.findCurrentRound(eq("t1"), eq("d1"), eq(type)))
                .thenReturn(Optional.of(round));
    }

    private void annotations(String roundId, RoundType type, Submission... submissions) {
        when(annotationRepository.findSubmissionsByRound(eq(roundId), nullable(String.class)))
                .thenReturn(List.of(submissions));
    }

    private static Submission active(String id, String annotatorId) {
        return new Submission(id, "t1", "d1", RoundType.STRUCTURED, "r1", annotatorId,
                NOW, "v1", "{}", SubmissionStatus.SUBMITTED, null);
    }

    private static Submission returned(String id, String annotatorId, LocalDateTime at,
                                       String reason) {
        return new Submission(id, "t1", "d1", RoundType.STRUCTURED, "r1", annotatorId,
                at, "v1", "{}", SubmissionStatus.RETURNED, reason);
    }

    private static DiagramReview review(String id, String result, List<String> errors,
                                        String roundId, LocalDateTime at) {
        return new DiagramReview(id, "t1", "d1", "dg1", "arb", at, result, errors, roundId);
    }

    private static AnnotationTask task(TaskStatus status, TaskWorkflow workflow) {
        return new AnnotationTask("t1", SystemType.ANNOTATION, "任务", "说明",
                NOW.plusDays(1), "v1", "d1", List.of("a1", "a2"), "arb",
                status, true, "mgr", NOW.minusDays(1), null, workflow);
    }
}
