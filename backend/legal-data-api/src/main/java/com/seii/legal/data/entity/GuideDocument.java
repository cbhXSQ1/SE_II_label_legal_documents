package com.seii.legal.data.entity;

import java.time.LocalDateTime;

/**
 * 指南完整文档：保留原始文件名/格式与转换后的网页预览 HTML。
 * 指南正文不再假设只有固定字段，资料阅读直接展示该文档。
 */
public record GuideDocument(
        String version,
        String fileName,
        String format,
        String htmlContent,
        LocalDateTime updatedAt
) {
}
