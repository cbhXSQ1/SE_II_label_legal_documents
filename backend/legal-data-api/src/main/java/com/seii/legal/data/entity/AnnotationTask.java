package com.seii.legal.data.entity;

import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.enums.TaskStatus;
import java.time.LocalDateTime;
import java.util.List;

public record AnnotationTask(
        String taskId,
        SystemType system,
        String name,
        String description,
        LocalDateTime deadline,
        String guideVersion,
        List<String> documentIds,
        List<String> annotatorIds,
        String arbiterId,
        TaskStatus status,
        boolean draftAllowed,
        String publisherId,
        LocalDateTime publishedAt,
        String withdrawReason,
        TaskWorkflow workflow
) {
    public AnnotationTask {
        // 旧数据或旧调用没有流程配置时按完整流程处理。
        if (workflow == null) {
            workflow = TaskWorkflow.full();
        }
    }

    /** 兼容旧调用：未指定流程配置时默认完整流程。 */
    public AnnotationTask(
            String taskId,
            SystemType system,
            String name,
            String description,
            LocalDateTime deadline,
            String guideVersion,
            List<String> documentIds,
            List<String> annotatorIds,
            String arbiterId,
            TaskStatus status,
            boolean draftAllowed,
            String publisherId,
            LocalDateTime publishedAt,
            String withdrawReason) {
        this(taskId, system, name, description, deadline, guideVersion, documentIds,
                annotatorIds, arbiterId, status, draftAllowed, publisherId, publishedAt,
                withdrawReason, TaskWorkflow.full());
    }
}
