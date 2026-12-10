package com.seii.legal.function.dto.teacher;

public record TargetedPointView(
        String pointId,
        double bestScore,
        String pointName
) {
    public TargetedPointView(String pointId, double bestScore) {
        this(pointId, bestScore, pointId);
    }
}
