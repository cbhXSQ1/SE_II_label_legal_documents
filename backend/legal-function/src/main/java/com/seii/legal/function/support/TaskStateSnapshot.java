package com.seii.legal.function.support;

import com.seii.legal.common.enums.TaskPhase;

/**
 * 任务状态统一派生快照：由 {@link TaskStateResolver} 计算，任务列表、详情、进度接口共用。
 */
public record TaskStateSnapshot(
        TaskPhase phase,
        String phaseLabel,
        boolean reopened,
        boolean returned,
        boolean annotatorsSubmitted,
        boolean roundSubmitted,
        boolean pendingArbitration,
        boolean pendingDiagramReview,
        boolean pendingFinalConfirm
) {
    public static TaskStateSnapshot simple(TaskPhase phase) {
        TaskPhase value = phase == null ? TaskPhase.DRAFT : phase;
        return new TaskStateSnapshot(value, value.label(), false, false, false, false,
                false, false, false);
    }

    public String phaseName() {
        return phase == null ? null : phase.name();
    }
}
