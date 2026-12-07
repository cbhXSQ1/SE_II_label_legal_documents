package com.seii.legal.data.entity;

import java.time.LocalDateTime;

public record PointScoreRow(
        String pointId,
        double score,
        String status,
        LocalDateTime submittedAt
) {
}
