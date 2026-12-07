package com.seii.legal.function.dto.task;

import java.util.List;

public record UpdateTaskCommand(
        String name,
        String description,
        String deadline,
        List<String> annotatorIds,
        String arbiterId,
        String arbiterReason,
        List<String> removeAnnotatorIds,
        Boolean stopReceiving
) {
    /** 兼容旧的四字段调用。 */
    public UpdateTaskCommand(
            String description,
            String deadline,
            List<String> annotatorIds,
            String arbiterId) {
        this(null, description, deadline, annotatorIds, arbiterId, null, null, null);
    }
}
