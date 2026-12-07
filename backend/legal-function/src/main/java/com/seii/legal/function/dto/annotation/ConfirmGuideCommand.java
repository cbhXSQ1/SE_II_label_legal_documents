package com.seii.legal.function.dto.annotation;

public record ConfirmGuideCommand(
        String taskId,
        boolean confirmed
) {
}
