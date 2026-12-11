package com.seii.legal.function.dto.student;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 练习作答页详情。status 为原始状态，statusCode/statusLabel 为有效状态（截止后为 CLOSED/已截止）。
 */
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
        String guideVersion
) {
}
