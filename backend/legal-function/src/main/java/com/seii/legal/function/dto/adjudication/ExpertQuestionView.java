package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.QuestionStatus;
import java.time.LocalDateTime;

/**
 * 专家问题读模型。
 *
 * <p>保留问题本身的定位字段，同时提供任务名、文书标题、原文区间、原文、指南条款
 * 与状态文案，使专家收件箱和仲裁员任务视图无需再回查提问现场。</p>
 */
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
        String replyId,
        String taskName,
        String documentTitle,
        Integer start,
        Integer end,
        String conflictText,
        String statusLabel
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
                askedAt, repliedAt, questionId, null, null, null, null, null,
                null, null, null, null, null, null);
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
                askedAt, repliedAt, id, conflictLabel, guideClause, annotatorResults, null, null,
                null, null, null, null, null, null);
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
                askedAt, repliedAt, id, conflictLabel, guideClause, annotatorResults, replyContent, null,
                null, null, null, null, null, null);
    }

    /** 兼容只补充 replyId 的十五字段调用（K2 之后的调用点）。 */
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
            String replyContent,
            String replyId) {
        this(questionId, taskId, documentId, conflictId, expertId, content, status,
                askedAt, repliedAt, id, conflictLabel, guideClause, annotatorResults, replyContent, replyId,
                null, null, null, null, null, null);
    }
}
