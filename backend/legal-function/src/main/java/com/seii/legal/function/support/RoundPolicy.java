package com.seii.legal.function.support;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.entity.TaskWorkflow;
import com.seii.legal.data.repository.AnnotationRepository;
import com.seii.legal.data.repository.TaskRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 轮次规则的唯一入口：任务状态到阶段/轮次类型的映射、当前轮次查询、
 * 每篇文书独立的轮次序号、以及阶段（切分/结构化）完成判定。
 *
 * <p>任务、标注、裁定都应通过本组件读取轮次，避免各自复制 roundOrder/findCurrentRound 组合。
 * 目前只替换了任务生命周期与任务读模型；裁定链路（K2）可直接复用同一组件。</p>
 */
@Component
public class RoundPolicy {

    private static final String ROUND_OPEN = "OPEN";

    /** 流程配置决定的首轮类型：跳过切分的流程直接从结构化开始。 */
    public RoundType initialRoundType(TaskWorkflow workflow) {
        return workflow != null && !workflow.cuttingRequired()
                ? RoundType.STRUCTURED : RoundType.CUTTING;
    }

    /** 任务状态当前所处的阶段类型；未知状态回退到流程首轮类型。 */
    public RoundType stageRoundType(TaskStatus status, TaskWorkflow workflow) {
        if (status == null) {
            return initialRoundType(workflow);
        }
        return switch (status) {
            case CUTTING_CONFIRMED, STRUCTURED_PENDING, CONFIRMED -> RoundType.STRUCTURED;
            case PUBLISHED, CUTTING_PENDING -> initialRoundType(workflow);
            default -> initialRoundType(workflow);
        };
    }

    /**
     * 当前轮次的类型优先顺序。进入结构化阶段后先看结构化轮，
     * 其余阶段先看切分轮；互相回退以兼容历史数据。
     */
    public List<RoundType> roundOrder(TaskStatus status) {
        if (status != null
                && (status == TaskStatus.CUTTING_CONFIRMED
                || status == TaskStatus.STRUCTURED_PENDING
                || status == TaskStatus.CONFIRMED)) {
            return List.of(RoundType.STRUCTURED, RoundType.CUTTING);
        }
        return List.of(RoundType.CUTTING, RoundType.STRUCTURED);
    }

    /** 查询某篇文书指定类型的 open 轮；type 为 null 时表示任意类型。 */
    public Optional<TaskRound> openRound(TaskRepository taskRepository, String taskId,
                                         String documentId, RoundType type) {
        if (type == null) {
            return taskRepository.findRounds(taskId, documentId).stream()
                    .filter(round -> round.closedAt() == null)
                    .max((left, right) -> Integer.compare(left.sequence(), right.sequence()));
        }
        return taskRepository.findCurrentRound(taskId, documentId, type);
    }

    /** 按任务状态推导某篇文书的当前轮次。 */
    public Optional<TaskRound> currentRound(TaskRepository taskRepository, String taskId,
                                            String documentId, TaskStatus status) {
        for (RoundType type : roundOrder(status)) {
            Optional<TaskRound> open = taskRepository.findCurrentRound(taskId, documentId, type);
            if (open.isPresent()) {
                return open;
            }
        }
        return Optional.empty();
    }

    public Optional<TaskRound> currentRound(TaskRepository taskRepository, AnnotationTask task,
                                            String documentId) {
        return currentRound(taskRepository, task.taskId(), documentId, task.status());
    }

    /**
     * 每篇文书各取一个当前轮次：优先 open 轮，其次最新历史轮。
     * 多文书任务互不阻塞，不会因为另一篇文书未提交而丢失本任务的轮次。
     */
    public List<TaskRound> currentRounds(TaskRepository taskRepository, AnnotationTask task) {
        List<TaskRound> selected = new ArrayList<>();
        for (String documentId : documents(task)) {
            TaskRound chosen = currentRound(taskRepository, task, documentId).orElse(null);
            if (chosen == null) {
                chosen = latestRound(taskRepository.findRounds(task.taskId(), documentId));
            }
            if (chosen != null) {
                selected.add(chosen);
            }
        }
        return selected;
    }

    public TaskRound latestRound(List<TaskRound> rounds) {
        TaskRound latest = null;
        for (TaskRound round : rounds) {
            if (latest == null || round.sequence() > latest.sequence()) {
                latest = round;
            }
        }
        return latest;
    }

    /** 轮次序号按“任务 + 文书 + 轮次类型”独立递增。 */
    public int nextSequence(TaskRepository taskRepository, String taskId,
                            String documentId, RoundType type) {
        return taskRepository.findRounds(taskId, documentId).stream()
                .filter(round -> round.type() == type)
                .mapToInt(TaskRound::sequence)
                .max()
                .orElse(0) + 1;
    }

    /**
     * 阶段完成判定：该阶段下每篇文书的当前轮都已收到全部标注员的提交。
     * 用于进度统计与后续裁定链路的统一判断。
     */
    public boolean stageComplete(TaskRepository taskRepository,
                                 AnnotationRepository annotationRepository,
                                 AnnotationTask task, RoundType type) {
        List<String> annotatorIds = task.annotatorIds() == null ? List.of() : task.annotatorIds();
        if (annotatorIds.isEmpty()) {
            return false;
        }
        for (String documentId : documents(task)) {
            TaskRound round = taskRepository.findCurrentRound(task.taskId(), documentId, type)
                    .orElse(null);
            if (round == null) {
                return false;
            }
            for (String annotatorId : annotatorIds) {
                if (!hasActiveSubmission(annotationRepository, round.roundId(), annotatorId)) {
                    return false;
                }
            }
        }
        return true;
    }

    public boolean hasActiveSubmission(AnnotationRepository annotationRepository,
                                       String roundId, String annotatorId) {
        List<Submission> submissions = annotationRepository.findSubmissionsByRound(roundId, annotatorId);
        return submissions != null && submissions.stream().anyMatch(RoundPolicy::active);
    }

    public static boolean active(Submission submission) {
        return submission != null
                && (submission.status() == SubmissionStatus.SUBMITTED
                || submission.status() == SubmissionStatus.LOCKED);
    }

    /** 任务包含的文书；旧任务只有 documentId 时回退为该单文书。 */
    public List<String> documents(AnnotationTask task) {
        if (task == null) {
            return List.of();
        }
        if (task.documentIds() != null && !task.documentIds().isEmpty()) {
            return task.documentIds().stream()
                    .filter(documentId -> documentId != null && !documentId.isBlank())
                    .distinct()
                    .toList();
        }
        return List.of();
    }

    public TaskRound openRound(String roundId, String taskId, String documentId,
                               RoundType type, int sequence, java.time.LocalDateTime openedAt) {
        return new TaskRound(roundId, taskId, documentId, type, sequence, ROUND_OPEN, openedAt, null);
    }
}
