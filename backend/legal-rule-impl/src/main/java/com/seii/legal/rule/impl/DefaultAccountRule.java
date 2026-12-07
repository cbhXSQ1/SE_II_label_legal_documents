package com.seii.legal.rule.impl;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.data.entity.Role;
import com.seii.legal.rule.identity.AccountRule;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class DefaultAccountRule implements AccountRule {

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
