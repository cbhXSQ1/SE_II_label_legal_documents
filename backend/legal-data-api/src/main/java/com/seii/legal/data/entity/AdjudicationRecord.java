package com.seii.legal.data.entity;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.VersionType;
import java.time.LocalDateTime;
import java.util.List;

public record AdjudicationRecord(
        String decisionId,
        String taskId,
        String documentId,
        RoundType round,
        String roundId,
        String conflictId,
        String differenceType,
        String differenceObject,
        String valueA,
        String valueB,
        String method,
        String result,
        String arbiterId,
        LocalDateTime decidedAt,
        String elementVersionId,
        String relationVersionId,
        String diagramId,
        String reason,
        String expertReplyId,
        String conflictKind,
        Integer targetStart,
        Integer targetEnd,
        String selectedAnnotatorId,
        String selectedPayload
) {
    /** 兼容旧调用：结构化字段为空时按历史裁定处理。 */
    public AdjudicationRecord(
            String decisionId,
            String taskId,
            String documentId,
            RoundType round,
            String roundId,
            String conflictId,
            String differenceType,
            String differenceObject,
            String valueA,
            String valueB,
            String method,
            String result,
            String arbiterId,
            LocalDateTime decidedAt,
            String elementVersionId,
            String relationVersionId,
            String diagramId,
            String reason,
            String expertReplyId) {
        this(decisionId, taskId, documentId, round, roundId, conflictId, differenceType,
                differenceObject, valueA, valueB, method, result, arbiterId, decidedAt,
                elementVersionId, relationVersionId, diagramId, reason, expertReplyId,
                null, null, null, null, null);
    }
}
