package com.seii.legal.common.enums;

/**
 * 任务细粒度阶段：由后端根据任务状态、当前轮次、提交/裁定/图示审查记录统一派生，
 * 持久化的 {@link TaskStatus} 保持不变以兼容历史数据。
 */
public enum TaskPhase {
    DRAFT("草稿"),
    CUTTING_ANNOTATING("切分标注中"),
    CUTTING_ARBITRATING("切分待裁定"),
    STRUCTURED_ANNOTATING("结构化标注中"),
    STRUCTURED_ARBITRATING("结构化待裁定"),
    DIAGRAM_REVIEW_PENDING("待图示审查"),
    FINAL_CONFIRM_PENDING("待最终确认"),
    CONFIRMED("已确认"),
    WITHDRAWN("已撤回");

    private final String label;

    TaskPhase(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String getLabel() {
        return label;
    }
}
