package com.seii.legal.function.dto;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;

public record ApplyCommand(
        String name,
        String unit,
        String account,
        SystemType system,
        IdentityType identity,
        String studentNo,
        String teacherNo,
        String note,
        String unitMode,
        String unitId,
        String newUnitName
) {
    public ApplyCommand(String name, String unit, String account, SystemType system,
                        IdentityType identity, String studentNo, String teacherNo, String note) {
        this(name, unit, account, system, identity, studentNo, teacherNo, note, null, null, null);
    }
}
