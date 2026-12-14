package com.seii.legal.data.entity;

import java.time.LocalDateTime;

public record PointScoreRow(
        String pointId,
        String studentId,
        String answerId,
        double score,
        String status,
        LocalDateTime submittedAt
) {
}
