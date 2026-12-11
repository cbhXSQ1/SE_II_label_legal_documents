package com.seii.legal.function.dto.teacher;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 练习任务保存命令。
 *
 * <p>{@code targeted} 标记“针对性练习”：发布时后端会重新校验薄弱知识点，
 * 没有薄弱知识点直接拒绝，避免前端绕过禁用按钮。
 * {@code requestId} 为可选幂等标识，重复双击同一请求时复用首次创建的任务。</p>
 */
public record ExerciseCommand(
        String id,
        String name,
        String description,
        LocalDateTime deadline,
        Boolean allowRedo,
        String guideVersion,
        String classId,
        List<String> questionIds,
        Boolean publish,
        Boolean targeted,
        String requestId
) {

    public ExerciseCommand(String id, String name, String description, LocalDateTime deadline,
            Boolean allowRedo, String guideVersion, String classId, List<String> questionIds) {
        this(id, name, description, deadline, allowRedo, guideVersion, classId, questionIds, true, null, null);
    }

    public ExerciseCommand(String id, String name, String description, LocalDateTime deadline,
            Boolean allowRedo, String guideVersion, String classId, List<String> questionIds,
            Boolean publish) {
        this(id, name, description, deadline, allowRedo, guideVersion, classId, questionIds, publish, null, null);
    }
}
