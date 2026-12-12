package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.RoundType;

/**
 * 提交专家问题的命令。除原有字段外，前端会带上冲突所在文书、轮次与区间上下文，
 * 后端仍会重新解析当前轮次并补齐任务/文书标题快照。
 */
public record ExpertQuestionCommand(
        String taskId,
        String conflictId,
        String guideClause,
        String conflictLabel,
        String annotatorResults,
        String expertId,
        String note,
        String documentId,
        RoundType round,
        Integer conflictStart,
        Integer conflictEnd,
        String conflictText,
        java.util.List<java.util.Map<String, Object>> diagram
) {
    /** 兼容未携带文书/区间上下文的旧调用。 */
    public ExpertQuestionCommand(
            String taskId,
            String conflictId,
            String guideClause,
            String conflictLabel,
            String annotatorResults,
            String expertId,
            String note) {
        this(taskId, conflictId, guideClause, conflictLabel, annotatorResults, expertId, note,
                null, null, null, null, null, java.util.List.of());
    }

    /** 兼容未携带图示的上下文调用。 */
    public ExpertQuestionCommand(
            String taskId,
            String conflictId,
            String guideClause,
            String conflictLabel,
            String annotatorResults,
            String expertId,
            String note,
            String documentId,
            RoundType round,
            Integer conflictStart,
            Integer conflictEnd,
            String conflictText) {
        this(taskId, conflictId, guideClause, conflictLabel, annotatorResults, expertId, note,
                documentId, round, conflictStart, conflictEnd, conflictText, java.util.List.of());
    }
}
