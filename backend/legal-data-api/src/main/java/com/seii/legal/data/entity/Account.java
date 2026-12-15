package com.seii.legal.data.entity;

import com.seii.legal.common.enums.AccountStatus;
import java.util.List;

public record Account(
        String accountId,
        String account,
        String password,
        String name,
        String unit,
        AccountStatus status,
        List<Role> roles,
        String unitId,
        String orgRole
) {
    public static final String ORG_ROLE_MEMBER = "MEMBER";
    public static final String ORG_ROLE_UNIT_ADMIN = "UNIT_ADMIN";

    public Account(String accountId, String account, String password, String name, String unit,
                   AccountStatus status, List<Role> roles) {
        this(accountId, account, password, name, unit, status, roles, null, ORG_ROLE_MEMBER);
    }
}
