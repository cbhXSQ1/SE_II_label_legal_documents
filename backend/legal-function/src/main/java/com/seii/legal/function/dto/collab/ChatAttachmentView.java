package com.seii.legal.function.dto.collab;

public record ChatAttachmentView(
        String attachmentId,
        String fileName,
        String contentType,
        long fileSize
) {
}
