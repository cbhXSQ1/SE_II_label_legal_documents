package com.seii.legal.function.dto.teachingadmin;

import java.util.List;

public record ImportResult(
        String importId,
        int classCount,
        int studentCount,
        List<String> duplicateStudentNos,
        List<ImportFailure> missingRows,
        List<String> unmatchedTeachers,
        List<CreatedStudentAccount> createdStudents
) {
    /** 新建学生账号的初始密码只在导入结果中展示一次。 */
    public record CreatedStudentAccount(
            String studentNo,
            String name,
            String initialPassword
    ) {
    }
}
