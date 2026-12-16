package com.seii.legal.function.dto.collab;

/** 任务讨论中引用的原文片段。 */
public record ChatQuote(
        String documentId,
        Integer start,
        Integer end,
        String text
) {
}
