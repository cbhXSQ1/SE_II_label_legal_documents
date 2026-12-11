package com.seii.legal.function.dto.teacher;

import java.util.List;

/**
 * 题目被练习任务引用的情况：删除/修改题目时提示“被 N 个练习任务使用”。
 * {@code message} 为可直接展示的中文摘要，页面无需自行拼接。
 */
public record QuestionUsageView(
        String questionId,
        int usageCount,
        List<String> exerciseIds,
        List<String> exerciseNames,
        String message
) {

    public static QuestionUsageView of(String questionId, List<String> exerciseIds, List<String> exerciseNames) {
        int count = exerciseIds == null ? 0 : exerciseIds.size();
        List<String> ids = exerciseIds == null ? List.of() : exerciseIds;
        List<String> names = exerciseNames == null ? List.of() : exerciseNames;
        String message = count == 0
                ? "该题目暂未被任何练习任务使用"
                : "该题目已被 " + count + " 个练习任务使用"
                        + (names.isEmpty() ? "" : "（" + String.join("、", names) + "）");
        return new QuestionUsageView(questionId, count, ids, names, message);
    }
}
