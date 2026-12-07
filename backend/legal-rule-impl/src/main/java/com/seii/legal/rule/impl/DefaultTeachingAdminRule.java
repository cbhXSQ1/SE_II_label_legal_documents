package com.seii.legal.rule.impl;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.ClassMember;
import com.seii.legal.data.entity.ImportRow;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.rule.teaching.TeachingAdminRule;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class DefaultTeachingAdminRule implements TeachingAdminRule {

    public DefaultTeachingAdminRule() {
    }

    @Override
    public String classAction(String classCode, List<TeachingClass> existing) {
        if (classCode == null || classCode.isBlank()) {
            return "班级编号不能为空";
        }
        if (existing == null || existing.isEmpty()) {
            return "新建班级";
        }
        String target = classCode.trim();
        boolean found = existing.stream()
                .anyMatch(item -> item != null
                        && item.classCode() != null
                        && target.equalsIgnoreCase(item.classCode().trim()));
        return found ? "更新已有班级" : "新建班级";
    }

    @Override
    public boolean uniqueStudentNo(String studentNo, List<Account> existing) {
        if (studentNo == null || studentNo.isBlank()) {
            return false;
        }
        if (existing == null || existing.isEmpty()) {
            return true;
        }
        String target = studentNo.trim();
        return existing.stream().noneMatch(item -> item != null
                && item.account() != null
                && target.equalsIgnoreCase(item.account().trim()));
    }

    @Override
    public String studentClass(String studentId, String classId, List<ClassMember> members) {
        if (studentId == null || studentId.isBlank() || classId == null || classId.isBlank()) {
            return "加入班级";
        }
        if (members == null || members.isEmpty()) {
            return "加入班级";
        }
        String targetClass = classId.trim();
        for (ClassMember member : members) {
            if (member == null || member.studentId() == null
                    || !studentId.trim().equals(member.studentId().trim())) {
                continue;
            }
            if (member.classId() != null && targetClass.equals(member.classId().trim())) {
                return "加入班级";
            }
            return "转班";
        }
        return "加入班级";
    }

    @Override
    public Optional<String> matchTeacher(String teacherNo, List<Account> teachers) {
        if (teacherNo == null || teacherNo.isBlank() || teachers == null || teachers.isEmpty()) {
            return Optional.empty();
        }
        String target = teacherNo.trim();
        for (Account teacher : teachers) {
            if (teacher == null) {
                continue;
            }
            if (teacher.account() != null && target.equalsIgnoreCase(teacher.account().trim())) {
                return Optional.ofNullable(teacher.accountId());
            }
            if (teacher.accountId() != null && target.equalsIgnoreCase(teacher.accountId().trim())) {
                return Optional.of(teacher.accountId());
            }
        }
        return Optional.empty();
    }

    @Override
    public ImportRow checkRow(ImportRow row) {
        List<String> errors = new ArrayList<>();
        if (row == null) {
            errors.add("缺少班级编号");
            errors.add("缺少学号");
            errors.add("缺少姓名");
            return new ImportRow(0, null, null, null, null, errors);
        }
        if (row.errors() != null) {
            for (String error : row.errors()) {
                if (error != null && !error.isBlank() && !errors.contains(error)) {
                    errors.add(error);
                }
            }
        }
        if (row.classNo() == null || row.classNo().isBlank()) {
            addError(errors, "缺少班级编号");
        }
        if (row.studentNo() == null || row.studentNo().isBlank()) {
            addError(errors, "缺少学号");
        }
        if (row.name() == null || row.name().isBlank()) {
            addError(errors, "缺少姓名");
        }
        return new ImportRow(row.rowNo(), row.classNo(), row.studentNo(), row.name(), row.teacherNo(), errors);
    }

    @Override
    public Account studentAccount(String studentNo, String name) {
        String account = studentNo == null ? null : studentNo.trim();
        String studentName = name == null ? null : name.trim();
        List<Role> roles = List.of(new Role(
                "STUDENT",
                "学生",
                SystemType.TEACHING));
        return new Account(null, account, account, studentName, null, AccountStatus.ENABLED, roles);
    }

    private void addError(List<String> errors, String error) {
        if (!errors.contains(error)) {
            errors.add(error);
        }
    }
}
