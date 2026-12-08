package com.seii.legal.rule.interval;

import java.util.List;

public record IntervalResult(
        double agreement,
        double difference,
        List<IntervalBlock> blocks
) {
}
