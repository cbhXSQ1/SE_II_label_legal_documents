package com.seii.legal.function.dto.student;

import java.time.LocalDateTime;
import java.util.List;

public record MaterialView(
        String id,
        String title,
        String type,
        String content,
        String guideVersion,
        List<String> points,
        List<String> pointNames,
        String fileId,
        String fileName,
        String fileFormat,
        String classId,
        String className,
        String status,
        LocalDateTime publishedAt,
        boolean studied,
        String completionStatus,
        long materialDurationSeconds,
        LocalDateTime readAt,
        LocalDateTime firstReadAt
) {
    public MaterialView(
            String id,
            String title,
            String type,
            String content,
            String guideVersion,
            List<String> points,
            String fileId,
            String fileName,
            String fileFormat,
            String classId,
            String className,
            String status,
            LocalDateTime publishedAt,
            boolean studied,
            String completionStatus,
            long materialDurationSeconds,
            LocalDateTime readAt,
            LocalDateTime firstReadAt) {
        this(id, title, type, content, guideVersion, points, points, fileId, fileName, fileFormat,
                classId, className, status, publishedAt, studied, completionStatus,
                materialDurationSeconds, readAt, firstReadAt);
    }
}
