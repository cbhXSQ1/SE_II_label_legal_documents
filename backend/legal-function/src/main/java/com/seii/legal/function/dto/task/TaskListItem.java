package com.seii.legal.function.dto.task;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.TaskWorkflow;
import java.util.List;

/**
 * 任务列表读模型。
 *
 * <p>{@code currentRoundType/currentRoundSequence/currentRoundId} 是后端统一推导的当前轮次，
 * {@code mySubmissionStatus} 为查看者本人的提交状态（已提交/未提交/无轮次），
 * {@code documents} 提供每篇文书的标题与案号，前端不再自行猜测状态或只展示第一篇文书。
 * {@code annotatorsSubmitted} 表示当前轮全部标注员均已提交，{@code roundSubmitted} 表示本轮裁定已由仲裁员提交冻结，
 * {@code pendingArbitration} 才表示真正等待仲裁员裁定的任务（全员已提交且本轮尚未提交裁定）。</p>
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
        boolean pendingArbitration
) {
    public TaskListItem {
        if (workflow == null) {
            workflow = TaskWorkflow.full();
        }
        if (documents == null) {
            documents = List.of();
        }
    }
}
