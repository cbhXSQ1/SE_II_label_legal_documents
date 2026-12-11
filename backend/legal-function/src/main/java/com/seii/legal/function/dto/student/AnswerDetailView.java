package com.seii.legal.function.dto.student;

import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.AnswerTiming;
import com.seii.legal.data.entity.TeacherFeedback;
import java.util.List;

/**
 * 作答详情读模型。
 * systemFeedback 只来自自动比对；teacherFeedback 独立返回，二者不再混用。
 * answerDurationSeconds 与班级统计、反馈页使用同一口径（answer_timing.duration_seconds）。
 */
public record AnswerDetailView(
        AnswerRecord answer,
        String statusCode,
        String statusLabel,
        List<AnswerItemView> items,
        List<DifferenceItemView> differences,
        String systemFeedback,
        TeacherFeedback teacherFeedback,
        AnswerTiming timing,
        long answerDurationSeconds
) {
}
