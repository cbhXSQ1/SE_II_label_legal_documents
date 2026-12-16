package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.RoundType;
import java.util.List;

/**
 * 裁定前退回某轮标注员提交：清空本轮已保存裁定/权威图示，提交置 RETURNED，任务由仲裁员重开。
 */
public record RoundReturnCommand(
        String taskId,
        String documentId,
        RoundType round,
        List<String> annotatorIds,
        String reason
) {
}
