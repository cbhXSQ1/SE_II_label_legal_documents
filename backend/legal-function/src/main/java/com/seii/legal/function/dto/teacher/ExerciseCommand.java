package com.seii.legal.function.dto.teacher;

import java.time.LocalDateTime;
import java.util.List;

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
        String requestId,
        String mode,
        Boolean aiReviewEnabled,
        String aiReviewTiming
) {
    public ExerciseCommand(String id, String name, String description, LocalDateTime deadline,
            Boolean allowRedo, String guideVersion, String classId, List<String> questionIds) {
        this(id, name, description, deadline, allowRedo, guideVersion, classId, questionIds,
                true, null, null, null, null, null);
    }

    public ExerciseCommand(String id, String name, String description, LocalDateTime deadline,
            Boolean allowRedo, String guideVersion, String classId, List<String> questionIds,
            Boolean publish) {
        this(id, name, description, deadline, allowRedo, guideVersion, classId, questionIds,
                publish, null, null, null, null, null);
    }

    public ExerciseCommand(String id, String name, String description, LocalDateTime deadline,
            Boolean allowRedo, String guideVersion, String classId, List<String> questionIds,
            Boolean publish, Boolean targeted, String requestId) {
        this(id, name, description, deadline, allowRedo, guideVersion, classId, questionIds,
                publish, targeted, requestId, null, null, null);
    }
}
