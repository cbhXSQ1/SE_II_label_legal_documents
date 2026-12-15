package com.seii.legal.function.dto;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.function.support.TimeFormats;

/**
 * 登录页匿名查询申请状态的安全视图。
 *
 * <p>只返回判断进度所必需的字段：姓名与登录账号均做掩码处理，
 * 不返回单位、申请说明、审批说明等 PII，避免匿名查询被用于人员画像。</p>
 */
public record ApplicationStatusView(
        String applicationId,
        String account,
        String name,
        SystemType system,
        String systemName,
        IdentityType identity,
        String identityName,
        ApplicationStatus status,
        String submittedAt,
        String loginUrl,
        String unitName,
        String approvalRoute,
        String generatedAccount,
        String initialPassword,
        String reviewNote
) {

    public static final String LOGIN_URL = "/login";

    public static ApplicationStatusView of(AccountApplication application) {
        return of(application, null, false);
    }

    public static ApplicationStatusView of(AccountApplication application, String unitName, boolean verified) {
        return of(application, unitName, verified, null);
    }

    public static ApplicationStatusView of(AccountApplication application, String unitName,
                                           boolean verified, String initialPassword) {
        if (application == null) {
            return null;
        }
        String time = TimeFormats.format(application.appliedAt());
        boolean approved = application.status() == ApplicationStatus.APPROVED;
        return new ApplicationStatusView(
                application.applicationId(),
                maskAccount(application.account()),
                maskName(application.name()),
                application.system(),
                application.system() == null ? null : application.system().displayName(),
                application.identity(),
                application.identity() == null ? null : application.identity().displayName(),
                application.status(),
                time,
                LOGIN_URL,
                verified ? unitName : null,
                verified ? application.unitMode() : null,
                verified && approved ? application.account() : null,
                verified && approved ? initialPassword : null,
                verified ? application.note() : null);
    }

    /** 姓名只保留首字，其余用 * 代替；单字姓名保留原字。 */
    static String maskName(String name) {
        if (name == null || name.isBlank()) {
            return name;
        }
        String trimmed = name.trim();
        if (trimmed.length() <= 1) {
            return trimmed;
        }
        return trimmed.charAt(0) + "*".repeat(Math.min(trimmed.length() - 1, 3));
    }

    /** 登录账号保留前两位与后两位，中间掩码；过短时只保留首位。 */
    static String maskAccount(String account) {
        if (account == null || account.isBlank()) {
            return account;
        }
        String trimmed = account.trim();
        if (trimmed.length() <= 2) {
            return trimmed.charAt(0) + "***";
        }
        if (trimmed.length() <= 4) {
            return trimmed.charAt(0) + "***" + trimmed.charAt(trimmed.length() - 1);
        }
        return trimmed.substring(0, 2) + "***" + trimmed.substring(trimmed.length() - 2);
    }
}
