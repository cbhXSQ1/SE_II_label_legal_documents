package com.seii.legal.rule.interval;

import java.util.List;

public record IntervalAnnotation(
        String annotatorId,
        String annotatorName,
        List<IntervalElement> elements
) {
}
