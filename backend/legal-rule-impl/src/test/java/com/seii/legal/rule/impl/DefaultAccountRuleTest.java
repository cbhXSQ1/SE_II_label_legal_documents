package com.seii.legal.rule.impl;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.Role;
import com.seii.legal.rule.identity.AccountRule;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultAccountRuleTest {

    private final DefaultAccountRule rule = new DefaultAccountRule();

    @Test
    void pendingApplicationTransitionsOnApprovalAction() {
        assertEquals(ApplicationStatus.APPROVED,
                rule.nextApplicationStatus(ApplicationStatus.PENDING, AccountRule.ApprovalAction.APPROVE));
        assertEquals(ApplicationStatus.RETURNED,
                rule.nextApplicationStatus(ApplicationStatus.PENDING, AccountRule.ApprovalAction.RETURN));
        assertEquals(ApplicationStatus.REJECTED,
                rule.nextApplicationStatus(ApplicationStatus.PENDING, AccountRule.ApprovalAction.REJECT));
    }

    @Test
    void nonPendingApplicationHasNoTransition() {
        assertNull(rule.nextApplicationStatus(ApplicationStatus.APPROVED,
                AccountRule.ApprovalAction.APPROVE));
        assertNull(rule.nextApplicationStatus(ApplicationStatus.REJECTED,
                AccountRule.ApprovalAction.RETURN));
        assertNull(rule.nextApplicationStatus(ApplicationStatus.PENDING, null));
        assertNull(rule.nextApplicationStatus(null, AccountRule.ApprovalAction.APPROVE));
    }

    @Test
    void atLeastOneRoleKeepsRemainingRole() {
        Role teacher = new Role("TEACHER", "教师", SystemType.TEACHING);
        Role student = new Role("STUDENT", "学生", SystemType.TEACHING);

        assertTrue(rule.atLeastOneRole(List.of(teacher), null));
        assertTrue(rule.atLeastOneRole(List.of(teacher, student), teacher));
        assertFalse(rule.atLeastOneRole(List.of(teacher), teacher));
        assertFalse(rule.atLeastOneRole(List.of(), null));
        assertFalse(rule.atLeastOneRole(null, null));
        assertFalse(rule.atLeastOneRole(java.util.Arrays.asList((Role) null), null));
    }

    @Test
    void cannotModifyOwnRole() {
        assertTrue(rule.canModifyOtherRole("admin-1", "user-2"));
        assertFalse(rule.canModifyOtherRole("admin-1", "admin-1"));
        assertFalse(rule.canModifyOtherRole(null, "user-2"));
        assertFalse(rule.canModifyOtherRole("admin-1", null));
        assertFalse(rule.canModifyOtherRole(" ", "user-2"));
    }

    @Test
    void adminCannotCombineWithBusinessRoles() {
        assertNull(rule.checkRoleCombination(List.of(IdentityType.ADMIN)));
        assertNull(rule.checkRoleCombination(List.of(IdentityType.ADMIN, IdentityType.TEACHING_ADMIN)));
        assertEquals("管理员不能与学生、教师、标注员等业务身份同时授予",
                rule.checkRoleCombination(List.of(IdentityType.ADMIN, IdentityType.STUDENT)));
        assertEquals("管理员不能与学生、教师、标注员等业务身份同时授予",
                rule.checkRoleCombination(List.of(IdentityType.ADMIN, IdentityType.ANNOTATOR)));
        assertEquals("管理员不能与学生、教师、标注员等业务身份同时授予",
                rule.checkRoleCombination(List.of(IdentityType.ADMIN, IdentityType.TEACHER)));
    }

    @Test
    void teachingAdminCannotCombineWithTeachingBusinessRoles() {
        assertEquals("教学系统管理员不能与教师或学生身份同时授予",
                rule.checkRoleCombination(List.of(IdentityType.TEACHING_ADMIN, IdentityType.TEACHER)));
        assertEquals("教学系统管理员不能与教师或学生身份同时授予",
                rule.checkRoleCombination(List.of(IdentityType.TEACHING_ADMIN, IdentityType.STUDENT)));
        assertNull(rule.checkRoleCombination(List.of(IdentityType.TEACHING_ADMIN)));
    }

    @Test
    void teachingAndAnnotationRolesMayCombine() {
        assertNull(rule.checkRoleCombination(List.of(IdentityType.STUDENT, IdentityType.ANNOTATOR)));
        assertNull(rule.checkRoleCombination(List.of(
                IdentityType.TEACHER, IdentityType.ANNOTATOR, IdentityType.ARBITER)));
        assertNull(rule.checkRoleCombination(List.of()));
        assertNull(rule.checkRoleCombination(null));
    }
}
