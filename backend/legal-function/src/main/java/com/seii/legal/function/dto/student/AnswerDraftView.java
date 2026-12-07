package com.seii.legal.function.dto.student;

import java.time.LocalDateTime;
import java.util.List;

public record AnswerDraftView(
        List<AnswerDraftItem> answers,
        LocalDateTime savedAt
) {
}
