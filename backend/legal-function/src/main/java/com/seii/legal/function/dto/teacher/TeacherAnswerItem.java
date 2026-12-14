package com.seii.legal.function.dto.teacher;

import java.time.LocalDateTime;

/**
 * 教师反馈页的作答列表项。statusCode/statusLabel 统一作答状态；
 * score 为 null 表示尚未评分；answerDurationSeconds 与其它页面同口径。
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
        Double score,
        String status,
        String statusCode,
        String statusLabel,
        long answerDurationSeconds,
        String classId,
        String className
) {
    public TeacherAnswerItem(String id, String answerId, String studentId, String student,
                             String exerciseId, String exercise, String task,
                             LocalDateTime submittedAt, Double score, String status,
                             String statusCode, String statusLabel, long answerDurationSeconds) {
        this(id, answerId, studentId, student, exerciseId, exercise, task, submittedAt,
                score, status, statusCode, statusLabel, answerDurationSeconds, null, null);
    }
}
