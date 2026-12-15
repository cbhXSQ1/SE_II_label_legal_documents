package com.seii.legal.data.entity;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import java.time.LocalDateTime;
import java.util.List;

public record AccountApplication(
        String applicationId,
        String account,
        String password,
        String name,
        String unit,
        SystemType system,
        IdentityType identity,
        ApplicationStatus status,
        LocalDateTime appliedAt,
        String approverId,
        LocalDateTime approvedAt,
        String note,
        String unitMode,
        String unitId,
        String requestedUnitName,
        String requestedUnitNameNorm,
        String studentNo,
        String teacherNo,
        String createdUnitId,
        String createdAccountId,
        String deliverySecret
) {
    public static final String UNIT_MODE_EXISTING = "EXISTING";
    public static final String UNIT_MODE_NEW = "NEW";

    public AccountApplication(String applicationId, String account, String password, String name, String unit,
                              SystemType system, IdentityType identity, ApplicationStatus status,
                              LocalDateTime appliedAt, String approverId, LocalDateTime approvedAt, String note) {
        this(applicationId, account, password, name, unit, system, identity, status, appliedAt, approverId,
                approvedAt, note, null, null, null, null, null, null, null, null, null);
    }
}
