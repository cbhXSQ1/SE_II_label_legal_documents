package com.seii.legal.function.dto.student;

import java.time.LocalDateTime;
import java.util.List;

public record AnswerSubmitCommand(
        String exerciseId,
        List<AnswerDraftItem> answers,
        String requestId,
        LocalDateTime startedAt,
        Long durationSeconds
) {

    public AnswerSubmitCommand(String exerciseId, List<AnswerDraftItem> answers, String requestId) {
        this(exerciseId, answers, requestId, null, null);
    }
}
