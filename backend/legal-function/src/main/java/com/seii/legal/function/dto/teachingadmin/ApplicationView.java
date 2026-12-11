package com.seii.legal.function.dto.teachingadmin;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.function.support.TimeFormats;

/**
 * 教学管理员审批列表与申请人自查共用的安全视图：只暴露审批所需字段，
 * 不包含密码、审批人标识等内部信息。
 *
 * <p>{@code id} 与 {@code applicationId} 同时提供，兼容前端既有字段命名；
 * {@code systemName}/{@code identityName} 为中文展示名，避免页面自行翻译枚举；
 * {@code loginUrl} 为审批通过后建议使用的登录入口。</p>
 */
public record ApplicationView(
        String id,
        String applicationId,
        String account,
        String name,
        String unit,
        SystemType system,
        String systemName,
        IdentityType identity,
        String identityName,
        ApplicationStatus status,
        String reason,
        String loginUrl,
        String submittedAt,
        String appliedAt
) {

    /** 登录页默认入口：审批通过后使用申请账号从登录页进入系统。 */
    public static final String LOGIN_URL = "/login";

    /**
     * 由申请记录构造安全视图；只映射展示字段，调用方无需再处理枚举中文名与时间格式。
     */
    public static ApplicationView of(AccountApplication application) {
        if (application == null) {
            return null;
        }
        String time = TimeFormats.format(application.appliedAt());
        return new ApplicationView(
                application.applicationId(),
                application.applicationId(),
                application.account(),
                application.name(),
                application.unit(),
                application.system(),
                application.system() == null ? null : application.system().displayName(),
                application.identity(),
                application.identity() == null ? null : application.identity().displayName(),
                application.status(),
                application.note(),
                LOGIN_URL,
                time,
                time);
    }
}
