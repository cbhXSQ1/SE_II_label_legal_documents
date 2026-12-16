package com.seii.legal.function.dto.collab;

import java.time.LocalDateTime;

public record DifficultQuestionView(
        String questionId,
        String taskId,
        String documentId,
        String documentTitle,
        Integer start,
        Integer end,
        String sourceText,
        String description,
        String handlingMethod,
        String createdBy,
        String createdByName,
        LocalDateTime createdAt,
        String updatedBy,
        String updatedByName,
        LocalDateTime updatedAt
) {
}
