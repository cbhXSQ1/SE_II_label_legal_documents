package com.seii.legal.rule.task;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.TaskStatus;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.CaseInfo;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.data.entity.TaskProgress;
import com.seii.legal.data.entity.TaskWorkflow;
import java.time.LocalDateTime;
import java.util.List;

public interface TaskRule {
    String recognizeDocumentType(String selectedType, byte[] file);

    TextRange locateReasoning(String text, String documentType);

    CaseInfo parseCaseInfo(String text, String documentType);

    List<String> checkCaseInfo(String documentType, CaseInfo info);

    List<String> checkPublish(AnnotationTask draft);

    TaskStatus nextStatus(TaskStatus current, TaskAction action);

    /**
     * 提交后的目标状态。被重开（REOPENED）的轮次需要按轮次类型回到对应的待定状态，
     * 否则任务会永久停在 REOPENED。
     */
    default TaskStatus submitStatus(TaskStatus current, RoundType round) {
        if (current == TaskStatus.REOPENED) {
            return round == RoundType.STRUCTURED
                    ? TaskStatus.STRUCTURED_PENDING : TaskStatus.CUTTING_PENDING;
        }
        // 仲裁员退回某位标注员的提交后，其余人已完成提交，任务会停留在“待定”状态；
        // 此时必须允许被退回者重新提交，否则图示审查不通过后无路可走。
        if (round == RoundType.STRUCTURED && current == TaskStatus.STRUCTURED_PENDING) {
            return TaskStatus.STRUCTURED_PENDING;
        }
        if (round == RoundType.CUTTING && current == TaskStatus.CUTTING_PENDING) {
            return TaskStatus.CUTTING_PENDING;
        }
        return nextStatus(current, TaskAction.SUBMIT);
    }

    TaskProgress progress(String taskId, List<Submission> submissions);

    boolean canSubmit(LocalDateTime deadline, LocalDateTime now);

    boolean hasEnoughAnnotators(List<String> annotatorIds);

    /** 开启仲裁时至少两名标注员；关闭仲裁时至少一名。 */
    default boolean hasEnoughAnnotators(List<String> annotatorIds, boolean arbitrationRequired) {
        if (arbitrationRequired) {
            return hasEnoughAnnotators(annotatorIds);
        }
        return annotatorIds != null && annotatorIds.stream()
                .anyMatch(id -> id != null && !id.isBlank());
    }

    boolean hasSingleArbiter(String arbiterId);

    /** 发布后进入的首个状态：默认保持切分流程，直接结构化模板由实现覆盖。 */
    default TaskStatus publishStatus(TaskWorkflow workflow) {
        return TaskStatus.PUBLISHED;
    }

    record TextRange(int start, int end) {
    }

    enum TaskAction {
        CREATE, PUBLISH, UPDATE, WITHDRAW, REOPEN, SUBMIT, RETURN, DECIDE, CONFIRM
    }
}
