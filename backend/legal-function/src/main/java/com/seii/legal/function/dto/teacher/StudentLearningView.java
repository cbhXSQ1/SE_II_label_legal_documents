package com.seii.legal.function.dto.teacher;

import java.util.List;

/**
 * 班级学习行读模型。
 * 分数无作答时返回 null（页面显示“—”）；薄弱知识点返回名称。
 * 用时拆分为作答用时 / 材料学习用时 / 总学习用时，均为秒。
 */
public record StudentLearningView(
        String id,
        String name,
        int practiceCount,
        Double bestScore,
        Double recentScore,
        String completion,
        List<String> weakPoints,
        List<WeakPointView> weakPointDetails,
        int materialsCompleted,
        int materialsTotal,
        int exercisesCompleted,
        int exercisesTotal,
        int submittedCount,
        Double averageScore,
        long answerDurationSeconds,
        long materialDurationSeconds,
        long totalLearningSeconds
) {
}
