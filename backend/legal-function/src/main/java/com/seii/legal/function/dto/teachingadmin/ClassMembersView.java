package com.seii.legal.function.dto.teachingadmin;

import java.util.List;

/**
 * 班级成员视图：{@code status} 保留原始英文码，
 * {@code statusLabel} 为中文展示值，{@code joinedAt} 为格式化后的时间字符串（yyyy-MM-dd HH:mm:ss）。
 */
public record ClassMembersView(
        List<Member> members,
        int studentCount
) {
    public record Member(
            String accountId,
            String account,
            String studentNo,
            String name,
            String status,
            String statusLabel,
            String joinedAt
    ) {
    }
}
