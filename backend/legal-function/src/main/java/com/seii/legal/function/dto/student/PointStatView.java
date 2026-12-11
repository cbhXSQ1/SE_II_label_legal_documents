package com.seii.legal.function.dto.student;

/**
 * 知识点掌握行。无作答时 bestScore/latestScore 为 null（页面显示“—”），0 分只表示真实 0 分。
 */
public record PointStatView(
        String pointId,
        String pointName,
        int practiceCount,
        Double bestScore,
        Double latestScore,
        String completionStatus
) {
}
