package com.seii.legal.function.dto.adjudication;

/**
 * 生成统一切分版本。sourceAnnotatorId 缺省时取当前轮次第一个有效提交的标注员。
 */
public record UnifiedCutCommand(
        String taskId,
        String documentId,
        String sourceAnnotatorId
) {
}
