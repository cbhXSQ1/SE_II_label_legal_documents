package com.seii.legal.function.dto.export;

public record ExportTaskView(
        String id,
        String name,
        String confirmedAt,
        int annotatorCount,
        String guideVersion,
        int documentCount,
        String documentTitles,
        int cutCount,
        int elementCount,
        int relationCount,
        int submissionCount,
        boolean exported,
        String lastExportedAt
) {
    public ExportTaskView(String id, String name, String confirmedAt,
                          int annotatorCount, String guideVersion) {
        this(id, name, confirmedAt, annotatorCount, guideVersion, 0, "", 0, 0, 0, 0, false, null);
    }
}
