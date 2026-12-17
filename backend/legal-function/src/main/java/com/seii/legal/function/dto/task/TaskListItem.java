package com.seii.legal.function.dto.task;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.TaskWorkflow;
import java.util.List;

/**
 * 任务列表读模型。
 *
 * <p>{@code currentRoundType/currentRoundSequence/currentRoundId} 是后端统一推导的当前轮次，
 * {@code mySubmissionStatus} 为查看者本人的提交状态（已提交/未提交/无轮次/已退回 RETURNED），
 * {@code documents} 提供每篇文书的标题与案号，前端不再自行猜测状态或只展示第一篇文书。
 * {@code annotatorsSubmitted} 表示当前轮全部标注员均已提交，{@code roundSubmitted} 表示本轮裁定已由仲裁员提交冻结，
 * {@code pendingArbitration} 才表示真正等待仲裁员裁定的任务（全员已提交且本轮尚未提交裁定）。</p>
 *
 * <p>{@code phase/phaseLabel/reopened/returned/pendingDiagramReview/pendingFinalConfirm}
 * 与详情、进度接口使用同一套 {@code TaskStateResolver} 派生规则。</p>
 */
public record TaskListItem(
        String id,
        String name,
        String guide,
        String due,
        TaskStatus status,
        boolean teaching,
        List<String> annotators,
        String arbiter,
        String documentId,
        List<String> annotatorIds,
        TaskWorkflow workflow,
        RoundType currentRoundType,
        Integer currentRoundSequence,
        String currentRoundId,
        String mySubmissionStatus,
        String mySubmissionAt,
        List<TaskDocumentView> documents,
        boolean annotatorsSubmitted,
        boolean roundSubmitted,
        boolean pendingArbitration,
        String phase,
        String phaseLabel,
        boolean reopened,
        boolean returned,
        boolean pendingDiagramReview,
        boolean pendingFinalConfirm,
        String myReturnReason,
        String arbiterId,
        String finalReviewerId,
        String finalReviewer
) {
    public TaskListItem {
        if (workflow == null) {
            workflow = TaskWorkflow.full();
        }
        if (documents == null) {
            documents = List.of();
        }
    }

    /** 兼容旧调用：未提供仲裁员/最终审核人账号字段时沿用既有展示名。 */
    public TaskListItem(
            String id,
            String name,
            String guide,
            String due,
            TaskStatus status,
            boolean teaching,
            List<String> annotators,
            String arbiter,
            String documentId,
            List<String> annotatorIds,
            TaskWorkflow workflow,
            RoundType currentRoundType,
            Integer currentRoundSequence,
            String currentRoundId,
            String mySubmissionStatus,
            String mySubmissionAt,
            List<TaskDocumentView> documents,
            boolean annotatorsSubmitted,
            boolean roundSubmitted,
            boolean pendingArbitration,
            String phase,
            String phaseLabel,
            boolean reopened,
            boolean returned,
            boolean pendingDiagramReview,
            boolean pendingFinalConfirm,
            String myReturnReason
    ) {
        this(id, name, guide, due, status, teaching, annotators, arbiter, documentId,
                annotatorIds, workflow, currentRoundType, currentRoundSequence, currentRoundId,
                mySubmissionStatus, mySubmissionAt, documents, annotatorsSubmitted,
                roundSubmitted, pendingArbitration, phase, phaseLabel, reopened, returned,
                pendingDiagramReview, pendingFinalConfirm, myReturnReason,
                arbiter, arbiter, arbiter);
    }

    /** 兼容旧调用：未提供细粒度状态字段时默认空/false。 */
    public TaskListItem(
            String id,
            String name,
            String guide,
            String due,
            TaskStatus status,
            boolean teaching,
            List<String> annotators,
            String arbiter,
            String documentId,
            List<String> annotatorIds,
            TaskWorkflow workflow,
            RoundType currentRoundType,
            Integer currentRoundSequence,
            String currentRoundId,
            String mySubmissionStatus,
            String mySubmissionAt,
            List<TaskDocumentView> documents,
            boolean annotatorsSubmitted,
            boolean roundSubmitted,
            boolean pendingArbitration
    ) {
        this(id, name, guide, due, status, teaching, annotators, arbiter, documentId,
                annotatorIds, workflow, currentRoundType, currentRoundSequence, currentRoundId,
                mySubmissionStatus, mySubmissionAt, documents, annotatorsSubmitted,
                roundSubmitted, pendingArbitration, null, null, false, false, false, false, null,
                arbiter, arbiter, arbiter);
    }
}
