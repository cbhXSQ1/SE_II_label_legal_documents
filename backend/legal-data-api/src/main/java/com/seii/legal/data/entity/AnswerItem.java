package com.seii.legal.data.entity;

import java.util.List;

public record AnswerItem(
        String itemId,
        String answerId,
        String questionId,
        String answer,
        double score,
        List<DifferenceItem> differences
) {
}
