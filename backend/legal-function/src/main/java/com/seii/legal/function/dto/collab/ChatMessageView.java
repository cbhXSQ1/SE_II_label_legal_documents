package com.seii.legal.function.dto.collab;

import java.time.LocalDateTime;
import java.util.List;

public record ChatMessageView(
        String messageId,
        String taskId,
        String senderId,
        String senderName,
        String senderRole,
        String content,
        ChatQuote quote,
        List<ChatAttachmentView> attachments,
        LocalDateTime createdAt
) {
}
