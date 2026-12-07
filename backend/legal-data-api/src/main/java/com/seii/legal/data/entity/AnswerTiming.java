package com.seii.legal.data.entity;

import java.time.LocalDateTime;

public record AnswerTiming(
        String answerId,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        long durationSeconds
) {
}
