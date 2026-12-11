package com.seii.legal.function.dto.teachingadmin;

/**
 * 审批通过后创建账号的一次性凭据。
 *
 * <p>临时密码只在本次审批响应中返回一次，不进入账号列表、申请查询等任何读取接口；
 * 账号首次登录后应立即修改密码。</p>
 */
public record ProvisionedAccountResult(
        String accountId,
        String account,
        String temporaryPassword,
        boolean mustChangePassword
) {
}
