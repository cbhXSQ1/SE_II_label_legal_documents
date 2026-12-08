package com.seii.legal.function.dto.adjudication;

import com.seii.legal.data.entity.TaskWorkflow;
import java.util.List;

/**
 * 任务级最终确认的只读检查结果，按任务下每篇文书汇总。
 */
public record FinalReadinessView(
        String taskId,
        String taskName,
        String status,
        TaskWorkflow workflow,
        List<DocumentReadinessView> documents,
        boolean ready
) {
}
