package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.RoundType;

public record DecideCommand(
        String taskId,
        String documentId,
        RoundType round,
        String conflictId,
        String differenceType,
        String differenceObject,
        String valueA,
        String valueB,
        String method,
        String result,
        String reason,
        String expertReplyId,
        String conflictKind,
        Integer targetStart,
        Integer targetEnd,
        String selectedAnnotatorId,
        String selectedPayload
) {
    /** 兼容旧前端/旧测试：没有结构化目标时由服务端从 conflictId 推导。 */
    public DecideCommand(
            String taskId,
            String documentId,
            RoundType round,
            String conflictId,
            String differenceType,
            String differenceObject,
            String valueA,
            String valueB,
            String method,
            String result,
            String reason,
            String expertReplyId) {
        this(taskId, documentId, round, conflictId, differenceType, differenceObject, valueA,
                valueB, method, result, reason, expertReplyId, null, null, null, null, null);
    }
}
