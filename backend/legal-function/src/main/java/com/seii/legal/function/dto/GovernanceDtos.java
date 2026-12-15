package com.seii.legal.function.dto;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import java.util.List;

/** 单位治理（账号审批、单位管理、单位成员）接口 DTO。 */
public final class GovernanceDtos {

    private GovernanceDtos() {
    }

    public record PublicUnit(String unitId, String name) {
    }

    public record GovernanceApplicationItem(
            String applicationId,
            String name,
            String unitMode,
            String unitId,
            String unitName,
            String requestedUnitName,
            SystemType system,
            String systemName,
            IdentityType identity,
            String identityName,
            String studentNo,
            String teacherNo,
            String note,
            ApplicationStatus status,
            String submittedAt,
            String account,
            String createdUnitId,
            String createdUnitName,
            String createdAccountId,
            String approverName,
            String reviewedAt,
            List<AdminDtos.ApprovalView> approvals
    ) {
    }

    public record ReviewUnitApplicationRequest(String action, String note, String unitName) {
    }

    public record GovernanceReviewResponse(
            String applicationId,
            ApplicationStatus status,
            String account,
            String unitId,
            String unitName,
            String message
    ) {
    }

    public record UnitView(
            String unitId,
            String name,
            String code,
            String status,
            String adminAccountId,
            String adminName,
            String adminLogin,
            long memberCount,
            String createdAt
    ) {
    }

    public record UnitStatusRequest(String status) {
    }

    public record TransferUnitAdminRequest(String accountId, String accountLogin) {
    }

    public record UnitMemberView(
            String accountId,
            String account,
            String name,
            String unit,
            List<String> roles,
            AccountStatus status,
            String orgRole
    ) {
    }
}
