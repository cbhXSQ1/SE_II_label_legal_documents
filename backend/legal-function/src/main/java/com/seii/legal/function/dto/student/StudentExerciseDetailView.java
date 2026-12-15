package com.seii.legal.function.dto.student;

import java.time.LocalDateTime;
import java.util.List;

public record StudentExerciseDetailView(
        String id,
        String name,
        LocalDateTime deadline,
        boolean allowRedo,
        String status,
        String statusCode,
        String statusLabel,
        boolean overdue,
        long remainingSeconds,
        boolean submitted,
        int attemptCount,
        List<StudentQuestionView> questions,
        String description,
        String guideVersion,
        String mode,
        boolean aiReviewEnabled,
        String aiReviewTiming
) {
}
