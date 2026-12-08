package com.seii.legal.function.dto.adjudication;

import java.util.List;

/**
 * 任务级最终确认中单篇文书的检查结果。
 * 每个开关只会影响对应的检查项，未开启的检查项视为通过且不产生阻塞项。
 */
public record DocumentReadinessView(
        String documentId,
        String documentTitle,
        boolean cuttingRequired,
        boolean unifiedCutReady,
        boolean arbitrationRequired,
        int decidedCount,
        int undecidedCount,
        boolean arbitrationReady,
        boolean diagramReviewRequired,
        boolean diagramReviewPassed,
        boolean finalVersionReady,
        List<String> blockers
) {
}
