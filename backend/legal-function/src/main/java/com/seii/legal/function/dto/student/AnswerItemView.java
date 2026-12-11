package com.seii.legal.function.dto.student;

import java.util.List;

/**
 * 本次作答的逐题明细。score 为 null 表示尚未评分（如待教师批改），页面显示“—”。
 */
public record AnswerItemView(
        String questionId,
        String type,
        String stem,
        String answer,
        Double score,
        List<DifferenceItemView> differences,
        String standardAnswer,
        int questionVersion,
        String documentId,
        String documentTitle,
        String documentText,
        String documentReasonText
) {
}
