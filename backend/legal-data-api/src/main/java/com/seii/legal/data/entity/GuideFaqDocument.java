package com.seii.legal.data.entity;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 疑难问题文档：记录按指南处理分歧时遇到的问题与解决办法。
 * 可作为全局资料供所有身份阅读，管理员负责维护。
 */
public record GuideFaqDocument(
        String faqId,
        String title,
        String guideVersion,
        String problem,
        String resolution,
        List<String> tags,
        String status,
        String authorId,
        String updatedBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
}
