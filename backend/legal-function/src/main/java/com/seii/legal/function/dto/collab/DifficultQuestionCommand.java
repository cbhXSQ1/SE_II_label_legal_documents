package com.seii.legal.function.dto.collab;

/** 手工填写疑难问题：对应文书、原文段、问题描述、处理方法（可选）。 */
public record DifficultQuestionCommand(
        String taskId,
        String documentId,
        Integer start,
        Integer end,
        String sourceText,
        String description,
        String handlingMethod
) {
}
