package com.seii.legal.function.dto.teachingadmin;

import java.util.List;

public record ImportPreviewResult(
        int classCount,
        int studentCount,
        int failedRowCount,
        List<String> duplicateStudentNos,
        List<ImportFailure> missingRows,
        List<String> unmatchedTeachers,
        List<ImportFailure> unmatchedTeacherRows,
        List<ImportPreviewRow> rows
) {
}
