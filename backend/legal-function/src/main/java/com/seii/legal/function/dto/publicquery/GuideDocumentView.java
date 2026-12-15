package com.seii.legal.function.dto.publicquery;

/**
 * 指南完整文档预览：html 为可安全展示的完整文档网页版本；hasFile 表示是否保留原件可下载。
 */
public record GuideDocumentView(
        String version,
        String fileName,
        String format,
        String html,
        boolean hasFile
) {
}
