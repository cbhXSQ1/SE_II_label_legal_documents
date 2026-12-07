package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.ImportRow;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.TeachingClass;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DefaultTeachingAdminRuleTest {

    private final DefaultTeachingAdminRule rule = new DefaultTeachingAdminRule();

    @Test
    void classActionCreatesOrUpdatesByClassCode() {
        TeachingClass existing = new TeachingClass(
                "c1", "CS-01", "一班", "t1", "2026", LocalDateTime.now());

        assertEquals("新建班级", rule.classAction("CS-02", List.of(existing)));
        assertEquals("更新已有班级", rule.classAction(" cs-01 ", List.of(existing)));
        assertEquals("班级编号不能为空", rule.classAction(" ", List.of(existing)));
    }

    @Test
    void uniqueStudentNoRejectsExistingAccount() {
        Account account = new Account("u1", "2026001", null, "学生", null,
                AccountStatus.ENABLED, List.of());

        assertFalse(rule.uniqueStudentNo("2026001", List.of(account)));
        assertTrue(rule.uniqueStudentNo("2026002", List.of(account)));
        assertFalse(rule.uniqueStudentNo(" ", List.of(account)));
    }

    @Test
    void studentClassJoinsOrTransfers() {
        ClassMember member = new ClassMember("c1", "s1", "2026001", LocalDateTime.now(), "ACTIVE");

        assertEquals("加入班级", rule.studentClass("s2", "c2", List.of(member)));
        assertEquals("加入班级", rule.studentClass("s1", "c1", List.of(member)));
        assertEquals("转班", rule.studentClass("s1", "c2", List.of(member)));
    }

    @Test
    void matchTeacherFindsAccountByTeacherNo() {
        Account teacher = new Account("u9", "T001", null, "教师", null,
                AccountStatus.ENABLED, List.of(new Role("TEACHER", "教师",
                com.seii.legal.common.enums.SystemType.TEACHING)));

        assertEquals(Optional.of("u9"), rule.matchTeacher("T001", List.of(teacher)));
        assertEquals(Optional.empty(), rule.matchTeacher("T002", List.of(teacher)));
        assertEquals(Optional.empty(), rule.matchTeacher(" ", List.of(teacher)));
    }

    @Test
    void checkRowReportsMissingRequiredFields() {
        ImportRow checked = rule.checkRow(new ImportRow(3, null, "2026001", " ", "T001", List.of()));

        assertTrue(checked.errors().contains("缺少班级编号"));
        assertTrue(checked.errors().contains("缺少姓名"));
        assertFalse(checked.errors().contains("缺少学号"));
    }

    @Test
    void checkRowPreservesExistingErrors() {
        ImportRow checked = rule.checkRow(new ImportRow(
                4, "C1", "S1", "学生", null, List.of("已有错误")));

        assertEquals(List.of("已有错误"), checked.errors());
    }

    @Test
    void studentAccountUsesStudentNoAndEnabledStatus() {
        Account account = rule.studentAccount(" 2026001 ", " 张三 ");

        assertEquals("2026001", account.account());
        assertEquals("张三", account.name());
        assertEquals(AccountStatus.ENABLED, account.status());
        assertEquals("STUDENT", account.roles().get(0).code());
    }
}
