package com.seii.legal.function.dto.publicquery;

/**
 * 资料阅读卡片缩略预览：html 为文档开头一小段安全 HTML；无法转换时仅返回原件信息。
 */
public record GuideThumbnailView(
        String version,
        String fileName,
        String format,
        String html,
        boolean hasFile,
        boolean hasHtml
) {
}
