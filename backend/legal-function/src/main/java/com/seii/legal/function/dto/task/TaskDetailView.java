package com.seii.legal.function.dto.task;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.TaskWorkflow;
import java.util.List;

public record TaskDetailView(
        String id,
        String name,
        String description,
        String deadline,
        String guideVersion,
        String documentId,
        List<String> documentIds,
        List<String> annotators,
        String arbiter,
        TaskStatus status,
        String publisher,
        String publishedAt,
        String withdrawReason,
        List<String> annotatorIds,
        TaskWorkflow workflow,
        List<TaskDocumentView> documents,
        RoundType currentRoundType,
        Integer currentRoundSequence,
        String currentRoundId,
        String phase,
        String phaseLabel,
        boolean reopened,
        boolean returned,
        boolean annotatorsSubmitted,
        boolean roundSubmitted,
        boolean pendingArbitration,
        boolean pendingDiagramReview,
        boolean pendingFinalConfirm
) {
    public TaskDetailView {
        if (workflow == null) {
            workflow = TaskWorkflow.full();
        }
        if (documents == null) {
            documents = List.of();
        }
    }

    /** 兼容旧调用：未提供细粒度状态字段时默认空/false。 */
    public TaskDetailView(
            String id,
            String name,
            String description,
            String deadline,
            String guideVersion,
            String documentId,
            List<String> documentIds,
            List<String> annotators,
            String arbiter,
            TaskStatus status,
            String publisher,
            String publishedAt,
            String withdrawReason,
            List<String> annotatorIds,
            TaskWorkflow workflow,
            List<TaskDocumentView> documents,
            RoundType currentRoundType,
            Integer currentRoundSequence,
            String currentRoundId
    ) {
        this(id, name, description, deadline, guideVersion, documentId, documentIds,
                annotators, arbiter, status, publisher, publishedAt, withdrawReason,
                annotatorIds, workflow, documents, currentRoundType, currentRoundSequence,
                currentRoundId, null, null, false, false, false, false, false, false, false);
    }
}
