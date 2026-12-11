package com.seii.legal.function.dto.teacher;

/**
 * 针对性练习的薄弱知识点行。bestScore 为 null 表示还没有作答记录。
 */
public record TargetedPointView(
        String pointId,
        Double bestScore,
        String pointName
) {
}
