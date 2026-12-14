package com.seii.legal.function.dto.export;

import com.seii.legal.rule.export.ExportRule;

/**
 * 再导入结果：{@code taskName} 为实际创建的任务名（默认追加“（导入）”后缀），
 * 供前端直接展示，避免用 preview 中的源任务名造成误解。
 */
public record ImportResult(
        String taskId,
        String taskName,
        ExportRule.ImportPreview preview,
        boolean guideVersionAvailable
) {
    public ImportResult(String taskId, String taskName, ExportRule.ImportPreview preview) {
        this(taskId, taskName, preview, false);
    }
}
