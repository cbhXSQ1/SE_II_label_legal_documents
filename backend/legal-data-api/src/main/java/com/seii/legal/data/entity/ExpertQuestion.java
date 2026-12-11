package com.seii.legal.data.entity;

import com.seii.legal.common.enums.QuestionStatus;
import java.time.LocalDateTime;

/**
 * 专家问题。除原有的任务/冲突定位外，K3 补齐了轮次、区间、原文与任务/文书标题快照，
 * 保证专家收件箱与仲裁员任务视图可以脱离提问现场独立展示。
 */
public record ExpertQuestion(
        String questionId,
        String taskId,
        String documentId,
        String conflictId,
        String expertId,
        String content,
        QuestionStatus status,
        LocalDateTime askedAt,
        LocalDateTime repliedAt,
        String roundId,
        Integer conflictStart,
        Integer conflictEnd,
        String conflictText,
        String taskNameSnapshot,
        String documentTitleSnapshot,
        String guideClause
) {
    /** 兼容迁移前的九字段调用（历史数据缺少上下文快照）。 */
    public ExpertQuestion(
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
                askedAt, repliedAt, null, null, null, null, null, null, null);
    }
}
