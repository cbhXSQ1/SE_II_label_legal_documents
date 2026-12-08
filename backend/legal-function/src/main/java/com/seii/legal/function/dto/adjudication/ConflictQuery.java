package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.RoundType;

public record ConflictQuery(
        String taskId,
        String documentId,
        RoundType round,
        String annotatorA,
        String annotatorB
) {
    public ConflictQuery(String taskId, String documentId, RoundType round) {
        this(taskId, documentId, round, null, null);
    }
}
