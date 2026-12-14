package com.seii.legal.function.dto.teacher;

import java.util.List;

/**
 * 教师反馈。逐题分与整卷分同时提交时，服务端以逐题分为准重算整卷分，
 * 避免 answer.score 与 exercise_answer_item.score 长期分叉。
 */
public record FeedbackCommand(
        String answerId,
        Double score,
        String feedback,
        List<ScoreItem> scores
) {
    public FeedbackCommand(String answerId, Double score, String feedback) {
        this(answerId, score, feedback, List.of());
    }
}
