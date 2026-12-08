package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.RoundType;
import java.util.List;

/**
 * 区间多人比对查询。{@code annotatorIds} 为空时取本轮全部提交。
 */
public record IntervalConflictQuery(
        String taskId,
        String documentId,
        RoundType round,
        List<String> annotatorIds
) {
}
