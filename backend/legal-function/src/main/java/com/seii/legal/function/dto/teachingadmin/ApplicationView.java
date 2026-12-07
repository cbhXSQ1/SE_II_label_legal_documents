package com.seii.legal.function.dto.teachingadmin;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;

/**
 * 教学管理员审批列表的安全视图：只暴露审批所需字段，不包含密码、审批人标识等内部信息。
 * {@code id} 与 {@code applicationId} 同时提供，兼容前端既有字段命名。
 */
public record ApplicationView(
        String id,
        String applicationId,
        String name,
        String unit,
        SystemType system,
        IdentityType identity,
        ApplicationStatus status,
        String reason,
        String submittedAt,
        String appliedAt
) {
}
