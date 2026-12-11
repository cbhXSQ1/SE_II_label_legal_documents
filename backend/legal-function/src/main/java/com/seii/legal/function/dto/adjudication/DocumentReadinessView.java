package com.seii.legal.function.dto.adjudication;

import java.util.List;

/**
 * 任务级最终确认中单篇文书的检查结果。
 * 每个开关只会影响对应的检查项，未开启的检查项视为通过且不产生阻塞项。
 *
 * <p>{@code stage} 与 {@code structuredReady} 来自统一轮次策略 {@code RoundPolicy}，
 * 空的结构化轮不会被误判为已完成。{@code unifiedCut*} 用于展示统一切分的来源标注员
 * 与实际采用版本。</p>
 */
public record DocumentReadinessView(
        String documentId,
        String documentTitle,
        String stage,
        boolean cuttingRequired,
        boolean unifiedCutReady,
        String unifiedCutVersionId,
        String unifiedCutSourceAnnotatorId,
        String unifiedCutSourceName,
        boolean structuredReady,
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
