package com.seii.legal.function.dto.task;

import com.seii.legal.data.entity.TaskWorkflow;
import java.util.List;

public record UpdateTaskCommand(
        String name,
        String description,
        String deadline,
        List<String> annotatorIds,
        String arbiterId,
        String arbiterReason,
        List<String> removeAnnotatorIds,
        Boolean stopReceiving,
        TaskWorkflow workflow,
        List<String> documentIds,
        String finalReviewerId
) {
    /** 兼容旧调用：未指定最终审核人时沿用任务原有规则。 */
    public UpdateTaskCommand(
            String name,
            String description,
            String deadline,
            List<String> annotatorIds,
            String arbiterId,
            String arbiterReason,
            List<String> removeAnnotatorIds,
            Boolean stopReceiving,
            TaskWorkflow workflow,
            List<String> documentIds) {
        this(name, description, deadline, annotatorIds, arbiterId, arbiterReason,
                removeAnnotatorIds, stopReceiving, workflow, documentIds, null);
    }

    /** 兼容旧调用：未指定多文书字段时沿用任务原有文书。 */
    public UpdateTaskCommand(
            String name,
            String description,
            String deadline,
            List<String> annotatorIds,
            String arbiterId,
            String arbiterReason,
            List<String> removeAnnotatorIds,
            Boolean stopReceiving,
            TaskWorkflow workflow) {
        this(name, description, deadline, annotatorIds, arbiterId, arbiterReason,
                removeAnnotatorIds, stopReceiving, workflow, null, null);
    }

    /** 兼容旧调用：未指定流程配置时沿用任务原流程。 */
    public UpdateTaskCommand(
            String name,
            String description,
            String deadline,
            List<String> annotatorIds,
            String arbiterId,
            String arbiterReason,
            List<String> removeAnnotatorIds,
            Boolean stopReceiving) {
        this(name, description, deadline, annotatorIds, arbiterId, arbiterReason,
                removeAnnotatorIds, stopReceiving, null, null, null);
    }

    /** 兼容旧的四字段调用。 */
    public UpdateTaskCommand(
            String description,
            String deadline,
            List<String> annotatorIds,
            String arbiterId) {
        this(null, description, deadline, annotatorIds, arbiterId, null, null, null, null, null, null);
    }
}
