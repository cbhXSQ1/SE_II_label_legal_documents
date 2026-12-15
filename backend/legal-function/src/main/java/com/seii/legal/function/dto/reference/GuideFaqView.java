package com.seii.legal.function.dto.reference;

import java.time.LocalDateTime;
import java.util.List;

public record GuideFaqView(
        String faqId,
        String title,
        String guideVersion,
        String problem,
        String resolution,
        List<String> tags,
        String status,
        String authorName,
        String updatedByName,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
