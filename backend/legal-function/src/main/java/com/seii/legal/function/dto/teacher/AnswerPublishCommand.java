package com.seii.legal.function.dto.teacher;

public record AnswerPublishCommand(
        String exerciseId,
        Boolean published
) {
}
