package com.seii.legal.function.dto.task;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.TaskStatus;
import java.util.List;

/**
 * 任务进度视图。
 *
 * <p>统计单位明确为“文书 × 标注员”：多文书任务下，每篇文书的每位标注员各计一份，
 * 不会把多篇文书的提交重复计成人数。旧字段 {@code due/submitted/unsubmitted/conflictCount/
 * confirmedCount} 保留以兼容旧页面，含义与新的 pair 统计保持一致。
 * {@code confirmedDocumentCount} 表示当前轮所有标注员都已提交的文书数。</p>
 *
 * <p>{@code phase/phaseLabel/reopened/returned/pendingDiagramReview/pendingFinalConfirm}
 * 与任务列表、详情共用 {@code TaskStateResolver} 的统一派生结果。</p>
 */
public record TaskProgressView(
        int due,
        int submitted,
        int unsubmitted,
        int conflictCount,
        int confirmedCount,
        List<AnnotatorProgress> annotators,
        int adjudicatedConflicts,
        int pendingConflicts,
        int annotatorCount,
        int documentCount,
        int submissionCount,
        int confirmedDocumentCount,
        RoundType currentRoundType,
        Integer currentRoundSequence,
        List<TaskDocumentView> documents,
        TaskStatus status,
        boolean annotatorsSubmitted,
        boolean roundSubmitted,
        boolean pendingArbitration,
        String phase,
        String phaseLabel,
        boolean reopened,
        boolean returned,
        boolean pendingDiagramReview,
        boolean pendingFinalConfirm
) {
    public TaskProgressView(int due, int submitted, int unsubmitted, int conflictCount,
                            int confirmedCount, List<AnnotatorProgress> annotators) {
        this(due, submitted, unsubmitted, conflictCount, confirmedCount, annotators,
                conflictCount, 0, due, 1, submitted, 0, null, null, List.of(), null,
                false, false, false, null, null, false, false, false, false);
    }

    /** 兼容旧调用：未提供轮次提交状态时按传统状态口径不标记待裁定。 */
    public TaskProgressView(int due, int submitted, int unsubmitted, int conflictCount,
                            int confirmedCount, List<AnnotatorProgress> annotators,
                            int adjudicatedConflicts, int pendingConflicts, int annotatorCount,
                            int documentCount, int submissionCount, int confirmedDocumentCount,
                            RoundType currentRoundType, Integer currentRoundSequence,
                            List<TaskDocumentView> documents, TaskStatus status) {
        this(due, submitted, unsubmitted, conflictCount, confirmedCount, annotators,
                adjudicatedConflicts, pendingConflicts, annotatorCount, documentCount,
                submissionCount, confirmedDocumentCount, currentRoundType,
                currentRoundSequence, documents, status, false, false, false,
                null, null, false, false, false, false);
    }

    /** 兼容新增细粒度字段前的 19 参构造器。 */
    public TaskProgressView(int due, int submitted, int unsubmitted, int conflictCount,
                            int confirmedCount, List<AnnotatorProgress> annotators,
                            int adjudicatedConflicts, int pendingConflicts, int annotatorCount,
                            int documentCount, int submissionCount, int confirmedDocumentCount,
                            RoundType currentRoundType, Integer currentRoundSequence,
                            List<TaskDocumentView> documents, TaskStatus status,
                            boolean annotatorsSubmitted, boolean roundSubmitted,
                            boolean pendingArbitration) {
        this(due, submitted, unsubmitted, conflictCount, confirmedCount, annotators,
                adjudicatedConflicts, pendingConflicts, annotatorCount, documentCount,
                submissionCount, confirmedDocumentCount, currentRoundType,
                currentRoundSequence, documents, status, annotatorsSubmitted, roundSubmitted,
                pendingArbitration, null, null, false, false, false, false);
    }
}
