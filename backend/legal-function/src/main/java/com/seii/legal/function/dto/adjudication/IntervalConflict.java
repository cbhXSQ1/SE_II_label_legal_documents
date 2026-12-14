package com.seii.legal.function.dto.adjudication;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 一个原文原子区间的多人标注差异行。
 *
 * <p>{@code conflictId} 固定为 {@code i-<start>-<end>}（关系行为 {@code r-<start>-<end>-<hash>}），
 * 与 {@code differenceObject} 一起保证同一原文区间可以被稳定定位、搜索和裁定。</p>
 *
 * <p>{@code expertStatus} 为 K3 增补的专家问题状态：NONE / WAITING_EXPERT / REPLIED，
 * 配合 {@code expertQuestionId} 让冲突表直接展示“等待专家/已回复”并阻止重复提交。</p>
 */
public record IntervalConflict(
        String conflictId,
        int start,
        int end,
        String text,
        String differenceType,
        List<IntervalValue> values,
        boolean decided,
        String selectedAnnotatorId,
        String selectedValue,
        String method,
        String reason,
        String expertStatus,
        String expertQuestionId,
        LocalDateTime decidedAt,
        String decidedByName
) {
    /** 兼容 K2 的十一字段调用（没有专家问题状态时视为 NONE）。 */
    public IntervalConflict(
            String conflictId,
            int start,
            int end,
            String text,
            String differenceType,
            List<IntervalValue> values,
            boolean decided,
            String selectedAnnotatorId,
            String selectedValue,
            String method,
            String reason) {
        this(conflictId, start, end, text, differenceType, values, decided,
                selectedAnnotatorId, selectedValue, method, reason, "NONE", null, null, null);
    }

    /** 兼容加入专家状态的十三字段调用，历史裁定时间与裁定人留空。 */
    public IntervalConflict(
            String conflictId,
            int start,
            int end,
            String text,
            String differenceType,
            List<IntervalValue> values,
            boolean decided,
            String selectedAnnotatorId,
            String selectedValue,
            String method,
            String reason,
            String expertStatus,
            String expertQuestionId) {
        this(conflictId, start, end, text, differenceType, values, decided,
                selectedAnnotatorId, selectedValue, method, reason, expertStatus, expertQuestionId,
                null, null);
    }
}
