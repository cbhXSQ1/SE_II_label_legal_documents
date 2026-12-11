package com.seii.legal.function.dto.publicquery;

import java.time.LocalDateTime;

/**
 * 当前生效指南版本。name 为由版本号派生的展示名（指南没有独立名称字段）。
 */
public record GuideCurrentView(
        String version,
        String name,
        LocalDateTime importedAt,
        String scope,
        String status,
        boolean current
) {
}
