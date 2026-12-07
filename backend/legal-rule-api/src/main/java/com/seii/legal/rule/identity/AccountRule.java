package com.seii.legal.rule.identity;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.Role;
import java.util.List;

public interface AccountRule {
    ApplicationStatus nextApplicationStatus(ApplicationStatus current, ApprovalAction action);

    /**
     * 校验角色组合是否合法。
     *
     * @return 合法时返回 {@code null}，否则返回可直接提示给用户的业务错误信息
     */
    String checkRoleCombination(List<IdentityType> roles);

    boolean atLeastOneRole(List<Role> roles, Role removed);

    boolean canModifyOtherRole(String operatorId, String targetAccountId);

    enum ApprovalAction {
        APPROVE, RETURN, REJECT
    }
}
