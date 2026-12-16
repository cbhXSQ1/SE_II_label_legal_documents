package com.seii.legal.function.support;

/**
 * 业务表单字段长度上限（与前端输入框 maxlength 约定保持一致）。
 * AI 工具 schema / 指令文案与后端命令校验共用同一组常量，避免两侧漂移。
 */
public final class FieldLimits {
    public static final int DECISION_REASON = 300;
    public static final int EXPERT_GUIDE_CLAUSE = 500;
    public static final int EXPERT_CONFLICT_LABEL = 200;
    public static final int EXPERT_ANNOTATOR_RESULTS = 2000;
    public static final int EXPERT_NOTE = 2000;
    public static final int CUT_REASON = 500;
    public static final int ELEMENT_REASON = 500;

    private FieldLimits() {
    }

    public static boolean exceeds(String value, int limit) {
        return value != null && value.trim().length() > limit;
    }
}
