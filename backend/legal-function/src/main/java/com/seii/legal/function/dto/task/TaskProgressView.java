package com.seii.legal.function.dto.task;

import java.util.List;

/**
 * 任务进度视图。
 *
 * <p>{@code conflictCount} 表示已裁定冲突数（历史字段，保持兼容），
 * {@code adjudicatedConflicts}/{@code pendingConflicts} 使用“已裁定/未裁定”语义，
 * 避免把已裁定数继续当作待裁定数展示。</p>
 */
public record TaskProgressView(
        int due,
        int submitted,
        int unsubmitted,
        int conflictCount,
        int confirmedCount,
        List<AnnotatorProgress> annotators,
        int adjudicatedConflicts,
        int pendingConflicts
) {
    public TaskProgressView(int due, int submitted, int unsubmitted, int conflictCount,
                            int confirmedCount, List<AnnotatorProgress> annotators) {
        this(due, submitted, unsubmitted, conflictCount, confirmedCount, annotators,
                conflictCount, 0);
    }
}
