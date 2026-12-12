package com.seii.legal.function.dto.adjudication;

public record ExpertReplyCommand(
        String questionId,
        String conclusion,
        String reason,
        Boolean needMore,
        Boolean unanswerable,
        java.util.List<java.util.Map<String, Object>> diagram
) {
    public ExpertReplyCommand(
            String questionId,
            String conclusion,
            String reason,
            Boolean needMore,
            Boolean unanswerable) {
        this(questionId, conclusion, reason, needMore, unanswerable, java.util.List.of());
    }
}
