package com.seii.legal.function.dto.collab;

import java.time.LocalDateTime;

/** 当前账号可参与的任务讨论群（按任务维度）。 */
public record ChatGroupView(
        String taskId,
        String taskName,
        String role,
        String latestMessageId,
        String latestSenderId,
        LocalDateTime latestMessageAt
) {
}
