package com.seii.legal.data.entity;

import java.time.LocalDateTime;

public record LearningRecord(
        String studentId,
        String materialId,
        LocalDateTime readAt,
        int durationSeconds,
        LocalDateTime firstReadAt
) {

    public LearningRecord(String studentId, String materialId, LocalDateTime readAt, int durationSeconds) {
        this(studentId, materialId, readAt, durationSeconds, readAt);
    }
}
