package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.QuestionStatus;
import java.time.LocalDateTime;

public record ExpertQuestionView(
        String questionId,
        String taskId,
        String documentId,
        String conflictId,
        String expertId,
        String content,
        QuestionStatus status,
        LocalDateTime askedAt,
        LocalDateTime repliedAt,
        String id,
        String conflictLabel,
        String guideClause,
        String annotatorResults
) {
    /** 兼容旧的九字段调用。 */
    public ExpertQuestionView(
            String questionId,
            String taskId,
            String documentId,
            String conflictId,
            String expertId,
            String content,
            QuestionStatus status,
            LocalDateTime askedAt,
            LocalDateTime repliedAt) {
        this(questionId, taskId, documentId, conflictId, expertId, content, status,
                askedAt, repliedAt, questionId, null, null, null);
    }
}
