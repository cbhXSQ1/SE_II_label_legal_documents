package com.seii.legal.function.dto.teacher;

import java.time.LocalDateTime;

/**
 * 教师反馈页使用的作答列表项，同时保留页面旧字段名。
 */
public record TeacherAnswerItem(
        String id,
        String answerId,
        String studentId,
        String student,
        String exerciseId,
        String exercise,
        String task,
        LocalDateTime submittedAt,
        double score,
        String status
) {
}
