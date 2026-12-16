package com.seii.legal.function.dto.adjudication;

import java.util.List;
import java.util.Map;

/** 仲裁员当前裁定进度对应的即时图示。 */
public record ResolvedDiagramView(
        String roundId,
        String baseAnnotatorId,
        String relationAnnotatorId,
        int elementCount,
        int relationCount,
        int decidedConflicts,
        int pendingConflicts,
        List<Map<String, Object>> diagram,
        List<Map<String, Object>> segments,
        List<Map<String, Object>> relations,
        String diagramId
) {
}
