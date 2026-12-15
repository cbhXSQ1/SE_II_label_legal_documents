package com.seii.legal.data.entity;

import java.time.LocalDateTime;

public record Unit(
        String unitId,
        String name,
        String nameNorm,
        String code,
        String status,
        String adminAccountId,
        String createdFromApplicationId,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_SUSPENDED = "SUSPENDED";
    public static final String STATUS_ARCHIVED = "ARCHIVED";
}
