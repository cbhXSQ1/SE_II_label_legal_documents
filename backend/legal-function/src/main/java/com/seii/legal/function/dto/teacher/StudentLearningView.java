package com.seii.legal.function.dto.teacher;

import java.util.List;

public record StudentLearningView(
        String id,
        String name,
        int practiceCount,
        double bestScore,
        double recentScore,
        String completion,
        List<String> weakPoints,
        int materialsCompleted,
        int materialsTotal,
        int exercisesCompleted,
        int exercisesTotal,
        int submittedCount,
        double averageScore,
        long studySeconds
) {
    public StudentLearningView(String id, String name, int practiceCount, double bestScore,
            double recentScore, String completion, List<String> weakPoints,
            int materialsCompleted, int materialsTotal, int exercisesCompleted,
            int exercisesTotal) {
        this(id, name, practiceCount, bestScore, recentScore, completion, weakPoints,
                materialsCompleted, materialsTotal, exercisesCompleted, exercisesTotal,
                0, 0.0, 0L);
    }
}
