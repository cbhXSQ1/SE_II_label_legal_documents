package com.seii.legal.rule.interval;

public record IntervalCell(
        String annotatorId,
        String annotatorName,
        String type,
        boolean covered,
        Integer elementStart,
        Integer elementEnd
) {
}
