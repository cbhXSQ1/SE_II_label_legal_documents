package com.seii.legal.function.dto.student;

import java.util.List;

/**
 * 作答页题目读模型。
 * 标注题需要展示裁判文书标题与原文（或裁判理由），因此随题目一起返回，页面不再回查文书面板。
 */
public record StudentQuestionView(
        String questionId,
        String type,
        String stem,
        String documentId,
        String documentTitle,
        String documentText,
        String documentReasonText,
        String difficulty,
        List<String> pointIds,
        List<String> options,
        String standardAnswer
) {
}
