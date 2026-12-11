package com.seii.legal.function.dto.student;

import java.time.LocalDateTime;

/**
 * 学生练习列表行。status 为原始状态（兼容旧数据），页面应消费 statusCode/statusLabel；
 * completionCode/completionLabel 表示学生自己的完成状态。
 */
public record ExerciseView(
        String id,
        String name,
        LocalDateTime deadline,
        boolean allowRedo,
        String status,
        String statusCode,
        String statusLabel,
        String completionStatus,
        String completionCode,
        String completionLabel,
        long remainingSeconds,
        boolean overdue,
        LocalDateTime createdAt,
        String description,
        String guideVersion
) {
}
