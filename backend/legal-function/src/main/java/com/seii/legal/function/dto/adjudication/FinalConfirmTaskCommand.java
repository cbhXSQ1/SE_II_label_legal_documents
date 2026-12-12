package com.seii.legal.function.dto.adjudication;

/**
 * 任务级最终确认，任务下所有文书通过检查后统一确认。
 */
public record FinalConfirmTaskCommand(
        String taskId,
        java.util.List<java.util.Map<String, Object>> diagram
) {
    public FinalConfirmTaskCommand(String taskId) {
        this(taskId, java.util.List.of());
    }
}
