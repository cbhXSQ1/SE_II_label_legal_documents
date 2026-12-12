package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.RoundType;
import java.util.List;
import java.util.Map;

/** 仲裁员保存当前裁定图示（保留拖动后的布局）。 */
public record SaveArbiterDiagramCommand(
        String taskId,
        String documentId,
        RoundType round,
        List<Map<String, Object>> diagram
) {
}
