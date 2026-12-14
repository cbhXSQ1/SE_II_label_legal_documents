package com.seii.legal.function.dto.profile;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.Role;
import com.seii.legal.function.dto.IdentityOptionView;
import java.util.List;

public record ProfileView(
        String accountId,
        String account,
        String name,
        String unit,
        List<Role> roles,
        SystemType currentSystem,
        IdentityType currentIdentity,
        String systemName,
        String identityName,
        List<IdentityOptionView> options
) {
}
