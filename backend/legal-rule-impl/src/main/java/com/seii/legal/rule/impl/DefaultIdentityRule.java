package com.seii.legal.rule.impl;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.Role;
import com.seii.legal.rule.identity.IdentityRule;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class DefaultIdentityRule implements IdentityRule {

    private static final Map<IdentityType, String> DESCRIPTIONS = Map.ofEntries(
            Map.entry(IdentityType.ADMIN, "审批新单位申请、管理单位与单位管理员、总览全局任务与配置"),
            Map.entry(IdentityType.UNIT_ADMIN, "审批本单位账号申请、管理本单位成员与任务"),
            Map.entry(IdentityType.TEACHING_ADMIN, "管理教师/学生账号、导入班级名单、查看教学系统账号与班级"),
            Map.entry(IdentityType.TASK_MANAGER, "上传文书、创建任务、查看进度、导出结果、处理标注任务"),
            Map.entry(IdentityType.ANNOTATOR, "阅读指南、切分文本、标注要素与关系、生成并确认图示"),
            Map.entry(IdentityType.ARBITER, "比对多人标注、裁定冲突、审查图示、确认最终版本"),
            Map.entry(IdentityType.EXPERT, "回复仲裁员提交的领域专家问题"),
            Map.entry(IdentityType.TEACHER, "知识点、学习材料、练习任务、班级学习情况等教学功能"),
            Map.entry(IdentityType.STUDENT, "学习材料、练习作答、查看差异与反馈、学习情况")
    );

    public DefaultIdentityRule() {
    }

    @Override
    public boolean hasRole(Account account, IdentityType identity) {
        if (account == null || identity == null || account.roles() == null) {
            return false;
        }
        for (Role role : account.roles()) {
            if (identity == resolve(role)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public DataScope resolveScope(LoginUser user, String taskId, String classId) {
        if (user == null || user.identity() == null) {
            return null;
        }
        return switch (user.identity()) {
            case ANNOTATOR, TASK_MANAGER -> DataScope.OWN_TASKS;
            case ARBITER, EXPERT -> DataScope.TASK_SUBMISSIONS;
            case TEACHER -> DataScope.OWN_CLASS;
            case STUDENT -> classId == null ? DataScope.OWN_ANSWERS : DataScope.OWN_CLASS;
            case ADMIN, UNIT_ADMIN -> DataScope.ALL_TASKS;
            case TEACHING_ADMIN -> DataScope.TEACHING_ACCOUNTS;
        };
    }

    @Override
    public boolean isEnabled(Account account) {
        return account != null && account.status() == AccountStatus.ENABLED;
    }

    @Override
    public List<IdentityOption> availableIdentities(Account account) {
        if (account == null || account.roles() == null) {
            return List.of();
        }
        List<IdentityOption> options = new ArrayList<>();
        Set<IdentityType> seen = EnumSet.noneOf(IdentityType.class);
        for (Role role : account.roles()) {
            IdentityType identity = resolve(role);
            if (identity == null || !seen.add(identity)) {
                continue;
            }
            SystemType system = role.system() != null ? role.system() : identity.defaultSystem();
            options.add(new IdentityOption(system, identity,
                    DESCRIPTIONS.getOrDefault(identity, identity.displayName())));
        }
        return List.copyOf(options);
    }

    private static IdentityType resolve(Role role) {
        if (role == null) {
            return null;
        }
        IdentityType identity = parse(role.code());
        if (identity != null) {
            return identity;
        }
        identity = parse(role.name());
        if (identity != null) {
            return identity;
        }
        return displayNameOf(role.code(), role.name());
    }

    private static IdentityType parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return IdentityType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static IdentityType displayNameOf(String code, String name) {
        for (IdentityType identity : IdentityType.values()) {
            if (identity.displayName().equals(trim(code)) || identity.displayName().equals(trim(name))) {
                return identity;
            }
        }
        return null;
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
