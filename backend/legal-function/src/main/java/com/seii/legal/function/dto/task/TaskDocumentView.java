package com.seii.legal.function.dto.task;

/**
 * 任务中文书摘要。列表/详情/进度共用，前端不再只显示第一篇文书。
 */
public record TaskDocumentView(
        String id,
        String title,
        String caseNo
) {
}
