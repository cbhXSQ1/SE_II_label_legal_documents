package com.seii.legal.data.entity;

import java.util.List;

public record AnswerItem(
        String itemId,
        String answerId,
        String questionId,
        String answer,
        double score,
        List<DifferenceItem> differences,
        int questionVersion
) {

    public AnswerItem(String itemId, String answerId, String questionId, String answer,
            double score, List<DifferenceItem> differences) {
        this(itemId, answerId, questionId, answer, score, differences, 0);
    }
}
