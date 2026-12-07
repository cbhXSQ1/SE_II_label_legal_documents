package com.seii.legal.function.dto.student;

import java.util.List;

public record StudentQuestionView(
        String questionId,
        String type,
        String stem,
        String documentId,
        String difficulty,
        List<String> pointIds,
        List<String> options,
        String standardAnswer
) {
}
