package com.seii.legal.function.support;

import com.seii.legal.common.xlsx.XlsxSheetWriter;
import java.util.List;

/**
 * 班级和学生名单导入模板。列顺序与前端提示保持一致。
 */
public final class TeachingImportTemplate {

    public static final String FILE_NAME = "班级学生导入模板.xlsx";
    public static final String SHEET_NAME = "班级学生名单";
    public static final List<String> HEADERS = List.of(
            "班级编号",
            "班级名称",
            "学期",
            "负责教师工号",
            "学生学号",
            "学生姓名");

    private TeachingImportTemplate() {
    }

    public static byte[] create() {
        return XlsxSheetWriter.write(SHEET_NAME, List.of(HEADERS));
    }
}
