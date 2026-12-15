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
        String documentId,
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
        if (workflow == null) {
            workflow = TaskWorkflow.full();
        }
    }

    /** 仅测试/旧调用：单文书模型下取列表第一份。 */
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
            String withdrawReason,
            TaskWorkflow workflow) {
        this(taskId, system, name, description, deadline, guideVersion,
                documentIds == null || documentIds.isEmpty() ? null : documentIds.get(0),
                annotatorIds, arbiterId, status, draftAllowed, publisherId, publishedAt,
                withdrawReason, workflow);
    }

    /** 仅测试/旧调用：单文书模型下取列表第一份。 */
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

    /** 单文书模型下的只读列表视图，兼容按文书遍历的内部代码。 */
    public List<String> documentIds() {
        return documentId == null || documentId.isBlank() ? List.of() : List.of(documentId);
    }

    public AnnotationTask(
            String taskId,
            SystemType system,
            String name,
            String description,
            LocalDateTime deadline,
            String guideVersion,
            String documentId,
            List<String> annotatorIds,
            String arbiterId,
            TaskStatus status,
            boolean draftAllowed,
            String publisherId,
            LocalDateTime publishedAt,
            String withdrawReason) {
        this(taskId, system, name, description, deadline, guideVersion, documentId,
                annotatorIds, arbiterId, status, draftAllowed, publisherId, publishedAt,
                withdrawReason, TaskWorkflow.full());
    }
}
