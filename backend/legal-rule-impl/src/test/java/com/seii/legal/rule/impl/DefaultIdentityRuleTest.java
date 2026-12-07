package com.seii.legal.rule.impl;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.DataScope;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.Role;
import com.seii.legal.rule.identity.IdentityRule;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultIdentityRuleTest {

    private final DefaultIdentityRule rule = new DefaultIdentityRule();

    @Test
    void hasRoleMatchesRoleCode() {
        Account account = account(AccountStatus.ENABLED,
                new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION),
                new Role("TEACHER", "教师", SystemType.TEACHING));

        assertTrue(rule.hasRole(account, IdentityType.ANNOTATOR));
        assertTrue(rule.hasRole(account, IdentityType.TEACHER));
        assertFalse(rule.hasRole(account, IdentityType.ARBITER));
        assertFalse(rule.hasRole(null, IdentityType.ANNOTATOR));
        assertFalse(rule.hasRole(account, null));
    }

    @Test
    void availableIdentitiesDeduplicatesAndSkipsNull() {
        Account account = account(AccountStatus.ENABLED,
                new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION),
                new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION),
                null,
                new Role("UNKNOWN", "未知", SystemType.ANNOTATION),
                new Role("TEACHER", "教师", SystemType.TEACHING));

        List<IdentityRule.IdentityOption> options = rule.availableIdentities(account);

        assertEquals(2, options.size());
        assertEquals(IdentityType.ANNOTATOR, options.get(0).identity());
        assertEquals(SystemType.ANNOTATION, options.get(0).system());
        assertEquals(IdentityType.TEACHER, options.get(1).identity());
        assertEquals(SystemType.TEACHING, options.get(1).system());
        assertFalse(options.get(0).description().isBlank());
    }

    @Test
    void availableIdentitiesUsesDefaultSystemWhenRoleSystemMissing() {
        Account account = account(AccountStatus.ENABLED,
                new Role("STUDENT", "学生", null));

        List<IdentityRule.IdentityOption> options = rule.availableIdentities(account);

        assertEquals(1, options.size());
        assertEquals(SystemType.TEACHING, options.get(0).system());
    }

    @Test
    void resolveScopeFollowsIdentity() {
        assertEquals(DataScope.OWN_TASKS, scope(IdentityType.ANNOTATOR));
        assertEquals(DataScope.OWN_TASKS, scope(IdentityType.TASK_MANAGER));
        assertEquals(DataScope.TASK_SUBMISSIONS, scope(IdentityType.ARBITER));
        assertEquals(DataScope.TASK_SUBMISSIONS, scope(IdentityType.EXPERT));
        assertEquals(DataScope.OWN_CLASS, scope(IdentityType.TEACHER));
        assertEquals(DataScope.OWN_CLASS, scope(IdentityType.STUDENT));
        assertEquals(DataScope.OWN_ANSWERS, rule.resolveScope(new LoginUser("a1",
                SystemType.TEACHING, IdentityType.STUDENT, "cred", LocalDateTime.now().plusHours(1)),
                null, null));
        assertEquals(DataScope.ALL_TASKS, scope(IdentityType.ADMIN));
        assertEquals(DataScope.TEACHING_ACCOUNTS, scope(IdentityType.TEACHING_ADMIN));
        assertNull(rule.resolveScope(null, "t1", "c1"));
        assertNull(rule.resolveScope(new LoginUser("a1", null, null, null, null), "t1", "c1"));
    }

    @Test
    void isEnabledRequiresEnabledStatus() {
        assertTrue(rule.isEnabled(account(AccountStatus.ENABLED)));
        assertFalse(rule.isEnabled(account(AccountStatus.DISABLED)));
        assertFalse(rule.isEnabled(null));
    }

    private DataScope scope(IdentityType identity) {
        return rule.resolveScope(new LoginUser("a1", SystemType.ANNOTATION, identity, "cred",
                LocalDateTime.now().plusHours(1)), "t1", "c1");
    }

    private static Account account(AccountStatus status, Role... roles) {
        return new Account("a1", "account", "secret", "name", "unit", status,
                java.util.Arrays.asList(roles));
    }
}
