package com.seii.legal.function.support;

import com.seii.legal.common.xlsx.XlsxSheetWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XlsxImportSupportTest {

    @Test
    void templateIsRealXlsxWithExpectedHeaders() {
        byte[] template = TeachingImportTemplate.create();

        assertTrue(template.length > 200);
        assertEquals(0x50, template[0]);
        assertEquals(0x4B, template[1]);

        List<XlsxSheetReader.SheetRow> rows = XlsxSheetReader.readFirstSheet(template);
        assertEquals(1, rows.size());
        assertEquals(1, rows.get(0).rowNumber());
        assertEquals(TeachingImportTemplate.HEADERS, rows.get(0).cells());
    }

    @Test
    void readsInlineStringsAndNumericCells() {
        byte[] workbook = XlsxSheetWriter.write("名单", List.of(
                List.of("班级编号", "班级名称", "学期", "负责教师工号", "学生学号", "学生姓名"),
                List.of("测试2601", "测试2601班", "2026-2027-1", "T001", "2026001", "张三"),
                List.of("测试2601", "", "", "", "", "")));

        List<XlsxSheetReader.SheetRow> rows = XlsxSheetReader.readFirstSheet(workbook);

        assertEquals(3, rows.size());
        assertEquals(1, rows.get(0).rowNumber());
        assertEquals(2, rows.get(1).rowNumber());
        assertEquals(List.of("测试2601", "测试2601班", "2026-2027-1", "T001", "2026001", "张三"),
                rows.get(1).cells());
        assertEquals(List.of("测试2601"), rows.get(2).cells());
    }

    @Test
    void readsSharedStringsWrittenByExcel() {
        byte[] workbook = workbookWithSharedStrings();

        List<XlsxSheetReader.SheetRow> rows = XlsxSheetReader.readFirstSheet(workbook);

        assertEquals(2, rows.size());
        assertEquals(List.of("班级编号", "学生学号"), rows.get(0).cells());
        assertEquals(List.of("测试2601", "2026001"), rows.get(1).cells());
    }

    @Test
    void rejectsPlainTextAndBrokenZip() {
        ImportFormatException text = assertThrows(ImportFormatException.class,
                () -> XlsxSheetReader.readFirstSheet("班级编号,学生学号\n测试2601,2026001"
                        .getBytes(StandardCharsets.UTF_8)));
        assertTrue(text.getMessage().contains(".xlsx"));

        ImportFormatException broken = assertThrows(ImportFormatException.class,
                () -> XlsxSheetReader.readFirstSheet(new byte[]{0x50, 0x4B, 0x03, 0x04, 0x01}));
        assertTrue(broken.getMessage().contains("Excel"));
    }

    @Test
    void rejectsZipBombAndOversizedEntryCount() throws Exception {
        ImportFormatException bomb = assertThrows(ImportFormatException.class,
                () -> XlsxSheetReader.readFirstSheet(zipBomb("xl/worksheets/sheet1.xml", 2 * 1024 * 1024)));
        assertTrue(bomb.getMessage().contains("压缩炸弹"));

        ImportFormatException manyEntries = assertThrows(ImportFormatException.class,
                () -> XlsxSheetReader.readFirstSheet(zipWithManyEntries()));
        assertTrue(manyEntries.getMessage().contains("压缩炸弹"));
    }

    private static byte[] zipBomb(String entryName, int size) throws IOException {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry(entryName));
            zip.write(new byte[size]);
            zip.closeEntry();
            zip.finish();
            return output.toByteArray();
        }
    }

    private static byte[] zipWithManyEntries() throws IOException {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            for (int index = 0; index < 2001; index++) {
                zip.putNextEntry(new ZipEntry("entry-" + index + ".txt"));
                zip.write('x');
                zip.closeEntry();
            }
            zip.finish();
            return output.toByteArray();
        }
    }

    private static byte[] workbookWithSharedStrings() {
        String worksheet = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"
                + "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c></row>"
                + "<row r=\"2\"><c r=\"A2\" t=\"s\"><v>2</v></c><c r=\"B2\"><v>2026001</v></c></row>"
                + "</sheetData></worksheet>";
        String sharedStrings = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"3\" uniqueCount=\"3\">"
                + "<si><t>班级编号</t></si>"
                + "<si><t>学生学号</t></si>"
                + "<si><r><t>测试</t></r><r><t>2601</t></r></si>"
                + "</sst>";
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            put(zip, "xl/sharedStrings.xml", sharedStrings);
            put(zip, "xl/worksheets/sheet1.xml", worksheet);
            zip.finish();
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
