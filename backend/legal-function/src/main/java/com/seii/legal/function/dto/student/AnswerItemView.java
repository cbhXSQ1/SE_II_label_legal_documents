package com.seii.legal.function.dto.student;

import com.seii.legal.data.entity.DifferenceItem;
import java.util.List;

public record AnswerItemView(
        String questionId,
        String type,
        String stem,
        String answer,
        double score,
        List<DifferenceItem> differences,
        String standardAnswer,
        int questionVersion
) {
}
