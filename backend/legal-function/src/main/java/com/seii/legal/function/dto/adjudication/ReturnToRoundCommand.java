package com.seii.legal.function.dto.adjudication;

/**
 * 退回到指定上游轮次：最终确认阶段由最终审核人退回结构化/切分轮，
 * 结构化待裁定阶段由任务仲裁员继续退回切分轮；必须填写原因。
 */
public record ReturnToRoundCommand(
        String taskId,
        String documentId,
        String targetRound,
        String reason
) {
}
