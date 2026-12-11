package com.seii.legal.function.dto.teacher;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 教师练习列表行。statusCode/statusLabel 由截止时间派生，截止后显示“已截止”。
 */
public record TeacherExerciseView(
        String id,
        String exerciseId,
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
        LocalDateTime createdAt
) {
}
