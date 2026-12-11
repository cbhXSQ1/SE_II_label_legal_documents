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
        String annotatorResults,
        String replyContent,
        String replyId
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
                askedAt, repliedAt, questionId, null, null, null, null, null);
    }

    /** 兼容加入冲突标签/指南条款等字段后的十三字段调用。 */
    public ExpertQuestionView(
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
            String annotatorResults) {
        this(questionId, taskId, documentId, conflictId, expertId, content, status,
                askedAt, repliedAt, id, conflictLabel, guideClause, annotatorResults, null, null);
    }

    /** 兼容未携带 replyId 的十四字段调用。 */
    public ExpertQuestionView(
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
            String annotatorResults,
            String replyContent) {
        this(questionId, taskId, documentId, conflictId, expertId, content, status,
                askedAt, repliedAt, id, conflictLabel, guideClause, annotatorResults, replyContent, null);
    }
}
