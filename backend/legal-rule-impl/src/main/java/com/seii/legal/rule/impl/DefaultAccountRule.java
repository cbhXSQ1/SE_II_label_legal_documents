package com.seii.legal.rule.impl;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.data.entity.Role;
import com.seii.legal.rule.identity.AccountRule;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class DefaultAccountRule implements AccountRule {

    private static final String ADMIN_CONFLICT = "管理员不能与学生、教师、标注员等业务身份同时授予";
    private static final String TEACHING_ADMIN_CONFLICT = "教学系统管理员不能与教师或学生身份同时授予";

    public DefaultAccountRule() {
    }

    @Override
    public ApplicationStatus nextApplicationStatus(ApplicationStatus current, ApprovalAction action) {
        if (current != ApplicationStatus.PENDING || action == null) {
            return null;
        }
        return switch (action) {
            case APPROVE -> ApplicationStatus.APPROVED;
            case RETURN -> ApplicationStatus.RETURNED;
            case REJECT -> ApplicationStatus.REJECTED;
        };
    }

    @Override
    public String checkRoleCombination(List<IdentityType> roles) {
        if (roles == null || roles.isEmpty()) {
            return null;
        }
        Set<IdentityType> selected = EnumSet.noneOf(IdentityType.class);
        for (IdentityType role : roles) {
            if (role != null) {
                selected.add(role);
            }
        }
        if (selected.contains(IdentityType.ADMIN)) {
            boolean businessRole = selected.stream()
                    .anyMatch(role -> role != IdentityType.ADMIN && role != IdentityType.TEACHING_ADMIN);
            if (businessRole) {
                return ADMIN_CONFLICT;
            }
        }
        if (selected.contains(IdentityType.TEACHING_ADMIN)
                && (selected.contains(IdentityType.TEACHER) || selected.contains(IdentityType.STUDENT))) {
            return TEACHING_ADMIN_CONFLICT;
        }
        return null;
    }

    @Override
    public boolean atLeastOneRole(List<Role> roles, Role removed) {
        if (roles == null) {
            return false;
        }
        int remaining = 0;
        for (Role role : roles) {
            if (role != null && !role.equals(removed)) {
                remaining++;
            }
        }
        return remaining >= 1;
    }

    @Override
    public boolean canModifyOtherRole(String operatorId, String targetAccountId) {
        if (operatorId == null || operatorId.isBlank()
                || targetAccountId == null || targetAccountId.isBlank()) {
            return false;
        }
        return !operatorId.equals(targetAccountId);
    }
}
