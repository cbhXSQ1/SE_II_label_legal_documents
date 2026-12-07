package com.seii.legal.function.dto.teachingadmin;

public record ImportPreviewRow(
        int row,
        String classNo,
        String className,
        String term,
        String teacherNo,
        String studentNo,
        String name,
        boolean valid,
        String reason
) {
}
