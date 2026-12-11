package com.seii.legal.function.dto.adjudication;

import java.time.LocalDateTime;
import java.util.List;

/** 供仲裁员图示审查页展示的持久化审查记录。 */
public record DiagramReviewView(
        String reviewId,
        String diagramId,
        String reviewerId,
        LocalDateTime reviewedAt,
        String result,
        List<String> errors
) {
}
