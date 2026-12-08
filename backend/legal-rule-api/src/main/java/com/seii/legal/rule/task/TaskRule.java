package com.seii.legal.rule.task;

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
