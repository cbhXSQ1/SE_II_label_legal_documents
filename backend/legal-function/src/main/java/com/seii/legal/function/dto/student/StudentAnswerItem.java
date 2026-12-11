package com.seii.legal.function.dto.student;

import java.time.LocalDateTime;

/**
 * 学生作答记录行（记录页 / 学习页共用）。
 * score 为 null 表示尚无确定分数（草稿或待批改），页面显示“—”。
 * answerDurationSeconds 与班级统计、反馈页同口径。
 */
public record StudentAnswerItem(
        String answerId,
        String exerciseId,
        LocalDateTime submittedAt,
        Double score,
        String status,
        String statusCode,
        String statusLabel,
        long answerDurationSeconds
) {
}
