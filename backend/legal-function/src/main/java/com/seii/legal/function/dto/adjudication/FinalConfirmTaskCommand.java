package com.seii.legal.function.dto.adjudication;

import java.util.List;
import java.util.Map;

/**
 * 任务级最终确认，任务下所有文书通过检查后统一确认。
 * {@code content} 非空时表示最终审核人在最终确认阶段直接编辑内容后确认。
 */
public record FinalConfirmTaskCommand(
        String taskId,
        List<Map<String, Object>> diagram,
        Map<String, Object> content
) {
    public FinalConfirmTaskCommand(String taskId) {
        this(taskId, List.of(), null);
    }

    public FinalConfirmTaskCommand(String taskId, List<Map<String, Object>> diagram) {
        this(taskId, diagram, null);
    }
}
