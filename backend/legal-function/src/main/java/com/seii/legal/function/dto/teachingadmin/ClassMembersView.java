package com.seii.legal.function.dto.teachingadmin;

import java.time.LocalDateTime;
import java.util.List;

public record ClassMembersView(
        List<Member> members,
        int studentCount
) {
    public record Member(
            String accountId,
            String studentNo,
            String name,
            String status,
            LocalDateTime joinedAt
    ) {
    }
}
