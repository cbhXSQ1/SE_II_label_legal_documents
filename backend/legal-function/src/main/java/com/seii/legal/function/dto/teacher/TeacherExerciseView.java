package com.seii.legal.function.dto.teacher;

import java.time.LocalDateTime;
import java.util.List;

public record TeacherExerciseView(
        String id,
        String name,
        String description,
        LocalDateTime deadline,
        boolean allowRedo,
        String guideVersion,
        String classId,
        List<String> questionIds,
        String status,
        String statusCode,
        String statusLabel,
        boolean answersPublished,
        LocalDateTime publishedAt,
        LocalDateTime createdAt,
        String mode,
        boolean aiReviewEnabled,
        String aiReviewTiming
) {
}
