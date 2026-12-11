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
        String currentRoundId
) {
    public TaskDetailView {
        if (workflow == null) {
            workflow = TaskWorkflow.full();
        }
        if (documents == null) {
            documents = List.of();
        }
    }
}
