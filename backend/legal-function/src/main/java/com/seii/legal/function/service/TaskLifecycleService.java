package com.seii.legal.function.service;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.support.RoundPolicy;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 任务/轮次生命周期：创建、发布、再发布、撤回、重开、最终确认都通过本服务维护轮次。
 *
 * <p>约定：每篇文书拥有独立的轮次序列；旧轮次关闭后其提交只作为只读历史，
 * 新轮次不会继承旧提交，避免撤回再发布后新标注员被历史提交阻塞。</p>
 */
@Service
public class TaskLifecycleService {

    private final TaskRepository taskRepository;
    private final RoundPolicy roundPolicy;

    public TaskLifecycleService(TaskRepository taskRepository, RoundPolicy roundPolicy) {
        this.taskRepository = taskRepository;
        this.roundPolicy = roundPolicy;
    }

    /**
     * 创建/发布时保证每篇文书都有首轮。已存在 open 轮时不重复创建，
     * 因此 create、publish、import 可以重复调用。
     */
    @Transactional
    public void ensureRounds(String taskId, List<String> documentIds, TaskWorkflow workflow) {
        if (taskId == null || documentIds == null || documentIds.isEmpty()) {
            return;
        }
        RoundType type = roundPolicy.initialRoundType(workflow);
        LocalDateTime now = LocalDateTime.now();
        for (String documentId : distinct(documentIds)) {
            List<TaskRound> rounds = taskRepository.findRounds(taskId, documentId);
            boolean hasOpen = rounds.stream().anyMatch(round -> round.closedAt() == null);
            if (hasOpen) {
                continue;
            }
            // 已有历史轮次说明是重新发布/重开场景，由 openNextRounds 显式轮转，避免产生重复首轮。
            if (!rounds.isEmpty()) {
                continue;
            }
            taskRepository.saveRound(roundPolicy.openRound(null, taskId, documentId, type, 1, now));
        }
    }

    @Transactional
    public void ensureRounds(AnnotationTask task) {
        if (task == null) {
            return;
        }
        ensureRounds(task.taskId(), roundPolicy.documents(task), task.workflow());
    }

    /**
     * 重新发布：为每篇文书关闭残留的 open 轮并开启新一轮。
     * 旧提交停留在旧轮次中，不进入当前轮。
     */
    @Transactional
    public void openNextRounds(AnnotationTask task) {
        if (task == null) {
            return;
        }
        RoundType type = roundPolicy.initialRoundType(task.workflow());
        openNextRounds(task.taskId(), roundPolicy.documents(task), type);
    }

    private void openNextRounds(String taskId, List<String> documentIds, RoundType type) {
        LocalDateTime now = LocalDateTime.now();
        for (String documentId : documentIds) {
            closeOpenRounds(taskId, documentId, now);
            int sequence = roundPolicy.nextSequence(taskRepository, taskId, documentId, type);
            taskRepository.saveRound(roundPolicy.openRound(
                    null, taskId, documentId, type, sequence, now));
        }
    }

    /** 撤回/最终确认：关闭全部 open 轮，历史提交保持只读。 */
    @Transactional
    public void closeAllRounds(AnnotationTask task) {
        if (task == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        for (String documentId : roundPolicy.documents(task)) {
            closeOpenRounds(task.taskId(), documentId, now);
        }
    }

    /**
     * 重开：只轮转目标文书（未指定文书时轮转全部），其他文书的当前轮保持不变。
     * 新轮沿用被重开轮次的类型与序号规则。
     */
    @Transactional
    public void reopen(AnnotationTask task, String documentId, Integer requestedRound) {
        if (task == null) {
            return;
        }
        List<String> targets = documentId == null || documentId.isBlank()
                ? roundPolicy.documents(task)
                : List.of(documentId);
        LocalDateTime now = LocalDateTime.now();
        for (String target : targets) {
            TaskRound current = requestedRound != null
                    ? findRoundBySequence(task.taskId(), target, requestedRound)
                    : roundPolicy.currentRound(taskRepository, task, target)
                            .orElseGet(() -> roundPolicy.latestRound(
                                    taskRepository.findRounds(task.taskId(), target)));
            RoundType type = current != null ? current.type() : roundPolicy.initialRoundType(task.workflow());
            closeOpenRounds(task.taskId(), target, now);
            int sequence = roundPolicy.nextSequence(taskRepository, task.taskId(), target, type);
            taskRepository.saveRound(roundPolicy.openRound(
                    null, task.taskId(), target, type, sequence, now));
        }
    }

    /**
     * 阶段裁定完成后的统一推进：关闭每篇文书当前 open 轮，按下一阶段类型开启新轮，
     * 并同步任务状态。返回 文档编号 -> 新轮次编号，供调用方复制统一切分等阶段产物。
     */
    @Transactional
    public java.util.Map<String, String> advanceStage(
            AnnotationTask task, RoundType nextType, TaskStatus nextStatus,
            String operatorId, LocalDateTime now) {
        java.util.Map<String, String> opened = new java.util.LinkedHashMap<>();
        if (task == null || nextType == null) {
            return opened;
        }
        for (String documentId : roundPolicy.documents(task)) {
            closeOpenRounds(task.taskId(), documentId, now);
            int sequence = roundPolicy.nextSequence(taskRepository, task.taskId(), documentId, nextType);
            String roundId = taskRepository.saveRound(roundPolicy.openRound(
                    null, task.taskId(), documentId, nextType, sequence, now));
            opened.put(documentId, roundId);
        }
        if (nextStatus != null && !opened.isEmpty()) {
            taskRepository.updateStatus(task.taskId(), nextStatus, operatorId, now);
        }
        return opened;
    }

    /**
     * 草稿调整文书或切分要求后，保证每篇文书都有与流程配置一致的首轮。
     */
    @Transactional
    public void syncDraftRounds(String taskId, List<String> previousDocumentIds,
                                List<String> documentIds, TaskWorkflow workflow) {
        RoundType expected = roundPolicy.initialRoundType(workflow);
        LocalDateTime now = LocalDateTime.now();
        for (String removed : distinct(previousDocumentIds)) {
            if (documentIds.contains(removed)) {
                continue;
            }
            closeOpenRounds(taskId, removed, now);
        }
        for (String documentId : distinct(documentIds)) {
            List<TaskRound> rounds = taskRepository.findRounds(taskId, documentId);
            boolean openExpected = rounds.stream()
                    .anyMatch(round -> round.type() == expected && round.closedAt() == null);
            if (openExpected) {
                continue;
            }
            closeOpenRounds(taskId, documentId, now);
            int sequence = roundPolicy.nextSequence(taskRepository, taskId, documentId, expected);
            taskRepository.saveRound(roundPolicy.openRound(
                    null, taskId, documentId, expected, sequence, now));
        }
    }

    private TaskRound findRoundBySequence(String taskId, String documentId, int sequence) {
        return taskRepository.findRounds(taskId, documentId).stream()
                .filter(round -> round.sequence() == sequence)
                .findFirst()
                .orElse(null);
    }

    private void closeOpenRounds(String taskId, String documentId, LocalDateTime now) {
        for (TaskRound round : taskRepository.findRounds(taskId, documentId)) {
            if (round.closedAt() == null) {
                taskRepository.closeRound(round.roundId(), now);
            }
        }
    }

    private static List<String> distinct(List<String> values) {
        if (values == null) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isBlank() && !result.contains(value)) {
                result.add(value);
            }
        }
        return result;
    }
}
