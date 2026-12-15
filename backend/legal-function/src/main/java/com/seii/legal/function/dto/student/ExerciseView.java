package com.seii.legal.function.dto.student;

import java.time.LocalDateTime;

public record ExerciseView(
        String id,
        String name,
        LocalDateTime deadline,
        boolean allowRedo,
        String status,
        String statusCode,
        String statusLabel,
        String completionStatus,
        String completionCode,
        String completionLabel,
        long remainingSeconds,
        boolean overdue,
        LocalDateTime createdAt,
        String description,
        String guideVersion,
        String mode,
        boolean aiReviewEnabled,
        String aiReviewTiming
) {
}
