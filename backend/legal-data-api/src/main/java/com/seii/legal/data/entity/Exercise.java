package com.seii.legal.data.entity;

import java.time.LocalDateTime;
import java.util.List;

public record Exercise(
        String exerciseId,
        String classId,
        String teacherId,
        String name,
        List<String> questionIds,
        LocalDateTime deadline,
        String status,
        LocalDateTime createdAt,
        String description,
        boolean allowRedo,
        String guideVersion,
        LocalDateTime publishedAt,
        boolean answersPublished,
        String mode,
        boolean aiReviewEnabled,
        String aiReviewTiming
) {
    public Exercise(String exerciseId, String classId, String teacherId, String name,
            List<String> questionIds, LocalDateTime deadline, String status, LocalDateTime createdAt,
            String description, boolean allowRedo, String guideVersion, LocalDateTime publishedAt,
            boolean answersPublished) {
        this(exerciseId, classId, teacherId, name, questionIds, deadline, status, createdAt,
                description, allowRedo, guideVersion, publishedAt, answersPublished,
                "HOMEWORK", true, "AFTER_SUBMIT");
    }

    public Exercise(String exerciseId, String classId, String teacherId, String name,
            List<String> questionIds, LocalDateTime deadline, String status, LocalDateTime createdAt,
            String description, boolean allowRedo, String guideVersion, LocalDateTime publishedAt) {
        this(exerciseId, classId, teacherId, name, questionIds, deadline, status, createdAt,
                description, allowRedo, guideVersion, publishedAt, false,
                "HOMEWORK", true, "AFTER_SUBMIT");
    }
}
