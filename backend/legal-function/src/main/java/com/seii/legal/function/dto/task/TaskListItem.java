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
 * {@code documents} 提供每篇文书的标题与案号，前端不再自行猜测状态或只展示第一篇文书。</p>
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
        List<TaskDocumentView> documents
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
