package com.seii.legal.function.dto.student;

import java.util.List;

/**
 * 提交结果。提交成功后页面可直接用 items 展示本次逐题作答与差异，无需再跳转作答记录。
 * score 为 null 表示自动比对未给出分数（待教师批改）。
 */
public record SubmitAnswerResult(
        String answerId,
        Double score,
        String status,
        String statusCode,
        String statusLabel,
        List<DifferenceItemView> differences,
        String systemFeedback,
        List<AnswerItemView> items,
        long answerDurationSeconds
) {
}
