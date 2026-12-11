package com.seii.legal.function.dto.teacher;

/**
 * 题目保存结果：{@code usageCount} 表示保存后该题目被多少个练习任务引用，
 * 页面可在修改成功后直接提示影响范围。
 */
public record QuestionResult(String id, int version, int usageCount) {

    public QuestionResult(String id, int version) {
        this(id, version, 0);
    }
}
