package com.seii.legal.function.dto.document;

/** 文书列表行：只使用文档 id，不再同时返回 id/taskId 两个语义相同字段。 */
public record DocumentListItemView(
        String id,
        String title,
        String caseNo,
        String type
) {
}
