package com.seii.legal.function.support;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 任务细粒度阶段与状态标志的唯一派生器。
 *
 * <p>持久化的 {@code TaskStatus} 保持历史口径不变，这里结合当前轮次、标注提交、
 * 轮次裁定提交与图示审查记录，统一算出 phase/phaseLabel 和前端需要的布尔标志，
 * 避免列表、详情、进度各页面各自按粗状态猜测。</p>
 */
@Component
public class TaskStateResolver {

    private final TaskRepository taskRepository;
    private final AnnotationRepository annotationRepository;
    private final AdjudicationRepository adjudicationRepository;
    private final RoundPolicy roundPolicy;

    public TaskStateResolver(TaskRepository taskRepository,
                             AnnotationRepository annotationRepository,
                             AdjudicationRepository adjudicationRepository,
                             RoundPolicy roundPolicy) {
        this.taskRepository = taskRepository;
        this.annotationRepository = annotationRepository;
        this.adjudicationRepository = adjudicationRepository;
        this.roundPolicy = roundPolicy;
    }

    public TaskStateSnapshot resolve(AnnotationTask task) {
        Objects.requireNonNull(task, "task");
        TaskStatus status = task.status();
        if (status == null || status == TaskStatus.DRAFT) {
            return TaskStateSnapshot.simple(TaskPhase.DRAFT);
        }
        if (status == TaskStatus.WITHDRAWN) {
            return TaskStateSnapshot.simple(TaskPhase.WITHDRAWN);
        }
        if (status == TaskStatus.CONFIRMED) {
            return TaskStateSnapshot.simple(TaskPhase.CONFIRMED);
        }

        TaskWorkflow workflow = task.workflow() == null ? TaskWorkflow.full() : task.workflow();
        List<TaskRound> rounds = roundPolicy.currentRounds(taskRepository, task);
        if (rounds == null) {
            rounds = List.of();
        }
        TaskRound currentRound = rounds.isEmpty() ? null : rounds.get(0);
        RoundType roundType = resolveRoundType(task, workflow, currentRound, rounds);
        boolean roundOpen = currentRound != null && currentRound.closedAt() == null;

        List<Submission> roundSubmissions = currentRound == null
                ? List.of() : safeSubmissions(annotationRepository.findSubmissionsByRound(
                        currentRound.roundId(), null));
        List<String> annotatorIds = distinctNonBlank(task.annotatorIds());
        boolean annotatorsSubmitted = roundOpen
                && !annotatorIds.isEmpty()
                && allAnnotatorsHaveActive(roundSubmissions, annotatorIds);
        boolean returned = currentRound != null
                && roundOpen
                && hasReturnedWaiting(roundSubmissions);
        boolean roundSubmitted = roundOpen
                && taskRepository.isRoundSubmitted(currentRound.roundId());
        boolean reopened = status == TaskStatus.REOPENED;

        TaskPhase phase;
        if (roundType == RoundType.CUTTING) {
            phase = annotatorsSubmitted && !roundSubmitted
                    ? TaskPhase.CUTTING_ARBITRATING
                    : TaskPhase.CUTTING_ANNOTATING;
        } else {
            if (annotatorsSubmitted && !roundSubmitted) {
                phase = TaskPhase.STRUCTURED_ARBITRATING;
            } else if (roundSubmitted && annotatorsSubmitted) {
                if (workflow.diagramReviewRequired()) {
                    phase = diagramReviewPassed(task, currentRound)
                            ? TaskPhase.FINAL_CONFIRM_PENDING
                            : TaskPhase.DIAGRAM_REVIEW_PENDING;
                } else {
                    phase = TaskPhase.FINAL_CONFIRM_PENDING;
                }
            } else {
                // 包含 structured 轮被退回后 roundSubmitted 仍为 true
                // 但 annotatorsSubmitted=false 的情况。
                phase = TaskPhase.STRUCTURED_ANNOTATING;
            }
        }

        String phaseLabel = phaseLabelOf(phase, returned, reopened);
        boolean pendingArbitration = phase == TaskPhase.CUTTING_ARBITRATING
                || phase == TaskPhase.STRUCTURED_ARBITRATING;
        boolean pendingDiagramReview = phase == TaskPhase.DIAGRAM_REVIEW_PENDING;
        boolean pendingFinalConfirm = phase == TaskPhase.FINAL_CONFIRM_PENDING;
        return new TaskStateSnapshot(phase, phaseLabel, reopened, returned,
                annotatorsSubmitted, roundSubmitted, pendingArbitration,
                pendingDiagramReview, pendingFinalConfirm);
    }

    private RoundType resolveRoundType(AnnotationTask task, TaskWorkflow workflow,
                                       TaskRound currentRound, List<TaskRound> rounds) {
        if (currentRound != null && currentRound.type() != null) {
            return currentRound.type();
        }
        if (rounds.isEmpty() && task.status() == TaskStatus.PUBLISHED
                && !workflow.cuttingRequired()) {
            return RoundType.STRUCTURED;
        }
        return workflow.cuttingRequired() ? RoundType.CUTTING : RoundType.STRUCTURED;
    }

    private String phaseLabelOf(TaskPhase phase, boolean returned, boolean reopened) {
        if (phase == TaskPhase.CUTTING_ANNOTATING && returned) {
            return "切分已退回待重交";
        }
        if (phase == TaskPhase.STRUCTURED_ANNOTATING && returned) {
            return "标注已退回待重交";
        }
        if (reopened && (phase == TaskPhase.CUTTING_ANNOTATING
                || phase == TaskPhase.CUTTING_ARBITRATING
                || phase == TaskPhase.STRUCTURED_ANNOTATING
                || phase == TaskPhase.STRUCTURED_ARBITRATING)) {
            return phase.label() + "（重开）";
        }
        return phase.label();
    }

    private boolean allAnnotatorsHaveActive(List<Submission> submissions, List<String> annotatorIds) {
        Set<String> activeAnnotators = new HashSet<>();
        for (Submission submission : submissions) {
            if (submission != null && RoundPolicy.active(submission)
                    && submission.annotatorId() != null) {
                activeAnnotators.add(submission.annotatorId());
            }
        }
        return activeAnnotators.containsAll(annotatorIds);
    }

    /**
     * 当前轮存在被退回待重交的提交：某位标注员没有 active 提交，且其最近一条提交状态为 RETURNED。
     */
    private boolean hasReturnedWaiting(List<Submission> submissions) {
        Map<String, List<Submission>> byAnnotator = new HashMap<>();
        for (Submission submission : submissions) {
            if (submission == null || submission.annotatorId() == null) {
                continue;
            }
            byAnnotator.computeIfAbsent(submission.annotatorId(), key -> new ArrayList<>())
                    .add(submission);
        }
        for (List<Submission> own : byAnnotator.values()) {
            boolean hasActive = own.stream().anyMatch(RoundPolicy::active);
            if (hasActive) {
                continue;
            }
            Submission latest = latestSubmission(own);
            if (latest != null && latest.status() == SubmissionStatus.RETURNED) {
                return true;
            }
        }
        return false;
    }

    private boolean diagramReviewPassed(AnnotationTask task, TaskRound currentRound) {
        if (currentRound == null || adjudicationRepository == null) {
            return false;
        }
        String documentId = task.documentId();
        List<DiagramReview> reviews;
        try {
            reviews = adjudicationRepository.findDiagramReviews(task.taskId(), documentId);
        } catch (RuntimeException ignored) {
            reviews = null;
        }
        if (reviews == null || reviews.isEmpty()) {
            return false;
        }
        List<DiagramReview> scoped = new ArrayList<>();
        for (DiagramReview review : reviews) {
            if (review == null) {
                continue;
            }
            if (review.roundId() == null || review.roundId().equals(currentRound.roundId())) {
                scoped.add(review);
            }
        }
        return reviewPassed(latestReview(scoped));
    }

    private static DiagramReview latestReview(List<DiagramReview> reviews) {
        if (reviews == null || reviews.isEmpty()) {
            return null;
        }
        return reviews.stream()
                .filter(Objects::nonNull)
                .max(Comparator
                        .comparing((DiagramReview review) -> review.reviewedAt() == null
                                ? LocalDateTime.MIN : review.reviewedAt())
                        .thenComparing(review -> review.reviewId() == null ? "" : review.reviewId()))
                .orElse(null);
    }

    private static boolean reviewPassed(DiagramReview review) {
        if (review == null || review.result() == null || review.result().isBlank()) {
            return false;
        }
        if (review.errors() != null && !review.errors().isEmpty()) {
            return false;
        }
        String result = review.result().trim().toUpperCase(Locale.ROOT);
        if (result.contains("不通过") || result.contains("未通过")) {
            return false;
        }
        return result.contains("通过")
                || result.equals("PASS")
                || result.equals("PASSED")
                || result.equals("APPROVED");
    }

    private static Submission latestSubmission(List<Submission> submissions) {
        Submission latest = null;
        for (Submission submission : submissions) {
            if (submission == null) {
                continue;
            }
            if (latest == null || isAfter(submission.submittedAt(), latest.submittedAt())) {
                latest = submission;
            }
        }
        return latest;
    }

    private static boolean isAfter(LocalDateTime left, LocalDateTime right) {
        if (left == null) {
            return false;
        }
        return right == null || left.isAfter(right);
    }

    private static List<Submission> safeSubmissions(List<Submission> submissions) {
        return submissions == null ? List.of() : submissions;
    }

    private static List<String> distinctNonBlank(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .toList();
    }
}
