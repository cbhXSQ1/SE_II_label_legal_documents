package com.seii.legal.function.dto.adjudication;

/**
 * 统一切分结果：明确来源标注员与实际采用的切分版本。
 */
public record UnifiedCutView(
        String sourceAnnotatorId,
        String sourceName,
        String cutVersionId
) {
}
