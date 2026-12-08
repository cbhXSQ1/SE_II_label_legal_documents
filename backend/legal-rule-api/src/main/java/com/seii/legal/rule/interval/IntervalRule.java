package com.seii.legal.rule.interval;

import java.util.List;

public interface IntervalRule {
    IntervalResult analyze(List<IntervalAnnotation> annotations, String documentText);
}
