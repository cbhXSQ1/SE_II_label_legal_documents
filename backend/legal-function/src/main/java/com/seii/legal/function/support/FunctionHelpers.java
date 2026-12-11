package com.seii.legal.function.support;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;

/**
 * 功能层内部轻量工具：统一分页默认值与枚举展示名。
 */
public final class FunctionHelpers {

    private FunctionHelpers() {
    }

    public static int normalizePage(Integer page) {
        return PageResult.normalizePage(page);
    }

    public static int normalizeSize(Integer size) {
        return PageResult.normalizeSize(size);
    }

    public static String identityName(IdentityType identity) {
        return identity == null ? "" : identity.displayName();
    }

    public static SystemType defaultSystem(IdentityType identity) {
        return identity == null ? SystemType.ANNOTATION : identity.defaultSystem();
    }
}
