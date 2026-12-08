package com.seii.legal.function.dto.adjudication;

import java.util.List;

public record CompareResult(
        double agreement,
        double difference,
        String versionA,
        String versionB,
        String nameA,
        String nameB,
        List<DifferenceItemView> items,
        boolean aboveEighty,
        String documentText,
        List<SegmentView> segmentsA,
        List<SegmentView> segmentsB
) {
}
