package com.seii.legal.function.dto.teachingadmin;

/**
 * 学生密码重置结果。临时密码仅在本次响应中返回一次。
 */
public record ResetPasswordResult(
        String accountId,
        String account,
        String temporaryPassword
) {
}
