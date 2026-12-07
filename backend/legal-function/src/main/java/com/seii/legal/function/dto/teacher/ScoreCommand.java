package com.seii.legal.function.dto.teacher;

import java.util.List;

public record ScoreCommand(
        String answerId,
        List<ScoreItem> scores,
        Double score
) {
}
