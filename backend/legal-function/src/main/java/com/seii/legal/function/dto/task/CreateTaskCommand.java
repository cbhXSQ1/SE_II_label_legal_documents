package com.seii.legal.function.dto.task;

import com.seii.legal.data.entity.TaskWorkflow;
import java.util.List;

public record CreateTaskCommand(
        String name,
        String description,
        String deadline,
        String guideVersion,
        String documentId,
        List<String> annotatorIds,
        String arbiterId,
        boolean draft,
        TaskWorkflow workflow,
        List<String> documentIds
) {
    /** 兼容旧调用：未指定多文书字段时使用单文书字段。 */
    public CreateTaskCommand(
            String name,
            String description,
            String deadline,
            String guideVersion,
            String documentId,
            List<String> annotatorIds,
            String arbiterId,
            boolean draft,
            TaskWorkflow workflow) {
        this(name, description, deadline, guideVersion, documentId, annotatorIds,
                arbiterId, draft, workflow, null);
    }

    /** 兼容旧调用：未指定流程配置时默认完整流程。 */
    public CreateTaskCommand(
            String name,
            String description,
            String deadline,
            String guideVersion,
            String documentId,
            List<String> annotatorIds,
            String arbiterId,
            boolean draft) {
        this(name, description, deadline, guideVersion, documentId, annotatorIds,
                arbiterId, draft, TaskWorkflow.full(), null);
    }
}
