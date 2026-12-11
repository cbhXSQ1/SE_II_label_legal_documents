package com.seii.legal.function.dto.annotation;

/**
 * 提交结果：除提交编号外，返回本次原子落库的版本链编号。
 * 前端可据此直接定位持久化图示，避免用临时图示 id 发起审查。
 */
public record SubmitView(
        String submissionId,
        String submittedAt,
        String cutVersionId,
        String elementVersionId,
        String relationVersionId,
        String diagramId
) {
    /** 兼容只关心提交编号的旧调用。 */
    public SubmitView(String submissionId, String submittedAt) {
        this(submissionId, submittedAt, null, null, null, null);
    }
}
