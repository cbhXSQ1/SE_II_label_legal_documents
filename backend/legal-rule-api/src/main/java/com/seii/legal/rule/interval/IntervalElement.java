package com.seii.legal.rule.interval;

public record IntervalElement(
        Integer start,
        Integer end,
        String text,
        String type
) {
}
