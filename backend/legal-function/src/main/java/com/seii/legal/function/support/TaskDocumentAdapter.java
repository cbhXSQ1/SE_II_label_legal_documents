package com.seii.legal.function.support;

import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class TaskDocumentAdapter {

    /**
     * 优先使用新的多文书入参，未提供时回退到旧的单文书字段。
     */
    public List<String> normalize(String documentId, List<String> documentIds) {
        if (documentIds != null && !documentIds.isEmpty()) {
            return documentIds.stream()
                    .filter(value -> value != null && !value.isBlank())
                    .distinct()
                    .toList();
        }
        return toDocumentIds(documentId);
    }

    public List<String> toDocumentIds(String documentId) {
        if (documentId == null || documentId.isBlank()) {
            return List.of();
        }
        return List.of(documentId);
    }

    public String toDocumentId(List<String> documentIds) {
        if (documentIds == null || documentIds.isEmpty()) {
            return null;
        }
        return documentIds.stream()
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse(null);
    }
}
