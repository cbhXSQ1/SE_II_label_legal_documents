package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.RoundType;

/** 提交/撤回某一轮裁定。 */
public record RoundSubmitCommand(
        String taskId,
        String documentId,
        RoundType round
) {
}
