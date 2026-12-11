package com.seii.legal.function.dto.teacher;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 教师材料列表行：补齐附件文件名/格式，列表可直接预览或下载。
 * statusCode/statusLabel 使用练习同一套材料状态口径。
 */
public record TeacherMaterialView(
        String id,
        String materialId,
        String title,
        String type,
        String guideVersion,
        String classId,
        String status,
        String statusCode,
        String statusLabel,
        List<String> pointIds,
        String content,
        String fileId,
        String fileName,
        String fileFormat,
        LocalDateTime publishedAt,
        LocalDateTime createdAt
) {
}
