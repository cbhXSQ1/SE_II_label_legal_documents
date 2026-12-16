package com.seii.legal.function.dto.adjudication;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 最终结果确认页所需的完整标注结果。 */
public record FinalResultView(
        String taskId,
        String taskName,
        String status,
        String guideVersion,
        String documentId,
        String documentTitle,
        String caseNo,
        String documentText,
        String confirmedBy,
        LocalDateTime confirmedAt,
        boolean finalVersionReady,
        int elementCount,
        int relationCount,
        int diagramNodeCount,
        int diagramRelationCount,
        List<Map<String, Object>> segments,
        List<Map<String, Object>> relations,
        List<Map<String, Object>> diagram
) {
}
