package com.seii.legal.function.dto.collab;

/** 当前账号可参与的任务讨论群（按任务维度）。 */
public record ChatGroupView(
        String taskId,
        String taskName,
        String role
) {
}
