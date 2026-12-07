package com.seii.legal.function.dto.student;

public record PointStatView(
        String pointId,
        String pointName,
        int practiceCount,
        double bestScore,
        double latestScore,
        String completionStatus
) {
}
