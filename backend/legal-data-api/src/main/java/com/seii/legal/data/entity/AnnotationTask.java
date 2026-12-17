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
        TaskWorkflow workflow,
        String finalReviewerId
) {
    public AnnotationTask {
        if (workflow == null) {
            workflow = TaskWorkflow.full();
        }
    }

    /** 最终审核人；历史数据或旧构造未显式指定时默认沿用仲裁员。 */
    public String effectiveFinalReviewerId() {
        return finalReviewerId == null || finalReviewerId.isBlank() ? arbiterId : finalReviewerId;
    }

    /** 兼容旧调用：未指定最终审核人时默认由仲裁员兼任。 */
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
            String withdrawReason,
            TaskWorkflow workflow) {
        this(taskId, system, name, description, deadline, guideVersion, documentId,
                annotatorIds, arbiterId, status, draftAllowed, publisherId, publishedAt,
                withdrawReason, workflow, arbiterId);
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
                withdrawReason, workflow, arbiterId);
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
        this(taskId, system, name, description, deadline, guideVersion,
                documentIds == null || documentIds.isEmpty() ? null : documentIds.get(0),
                annotatorIds, arbiterId, status, draftAllowed, publisherId, publishedAt,
                withdrawReason, TaskWorkflow.full(), arbiterId);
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
                withdrawReason, TaskWorkflow.full(), arbiterId);
    }
}
