package com.seii.legal.rule.interval;

import java.util.List;

public record IntervalBlock(
        int start,
        int end,
        String text,
        List<IntervalCell> cells
) {
}
