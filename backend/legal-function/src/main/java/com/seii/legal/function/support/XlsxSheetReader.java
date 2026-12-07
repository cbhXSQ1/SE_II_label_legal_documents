package com.seii.legal.function.support;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * 最小 XLSX 读取器：使用 JDK 自带的 zip + StAX，只读取第一个工作表。
 *
 * <p>支持 Excel 常见的共享字符串（{@code t="s"}）、内联字符串（{@code t="inlineStr"}）和数值单元格。
 * 读取失败统一抛出 {@link ImportFormatException}，避免二进制内容被当成文本解析。</p>
 */
public final class XlsxSheetReader {

    private static final byte[] ZIP_MAGIC = {0x50, 0x4B, 0x03, 0x04};
    private static final int MAX_ENTRY_BYTES = 32 * 1024 * 1024;

    private XlsxSheetReader() {
    }

    public static List<SheetRow> readFirstSheet(byte[] content) {
        if (content == null || content.length == 0) {
            throw new ImportFormatException("导入文件为空，请下载模板填写后再上传");
        }
        if (!isZip(content)) {
            throw new ImportFormatException("仅支持 .xlsx 格式的 Excel 文件，请下载模板填写后上传");
        }
        Map<String, byte[]> entries = unzip(content);
        String sheetPath = firstSheetPath(entries);
        if (sheetPath == null) {
            throw new ImportFormatException("Excel 文件中没有找到工作表，请使用下载的模板");
        }
        try {
            List<String> sharedStrings = entries.containsKey("xl/sharedStrings.xml")
                    ? readSharedStrings(entries.get("xl/sharedStrings.xml"))
                    : List.of();
            return readSheet(entries.get(sheetPath), sharedStrings);
        } catch (XMLStreamException exception) {
            throw new ImportFormatException("Excel 文件内容无法解析，请使用下载的模板重新填写", exception);
        }
    }

    private static boolean isZip(byte[] content) {
        if (content.length < ZIP_MAGIC.length) {
            return false;
        }
        for (int index = 0; index < ZIP_MAGIC.length; index++) {
            if (content[index] != ZIP_MAGIC[index]) {
                return false;
            }
        }
        return true;
    }

    private static Map<String, byte[]> unzip(byte[] content) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (InputStream input = new ByteArrayInputStream(content);
             ZipInputStream zip = new ZipInputStream(input, StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    zip.closeEntry();
                    continue;
                }
                byte[] bytes = readEntry(zip);
                entries.put(entry.getName().replace('\\', '/'), bytes);
                zip.closeEntry();
            }
        } catch (IOException exception) {
            throw new ImportFormatException("Excel 文件无法读取，请确认文件未损坏", exception);
        }
        if (entries.isEmpty()) {
            throw new ImportFormatException("Excel 文件无法读取，请确认文件未损坏");
        }
        return entries;
    }

    private static byte[] readEntry(ZipInputStream zip) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = zip.read(buffer)) >= 0) {
            total += read;
            if (total > MAX_ENTRY_BYTES) {
                throw new IOException("entry too large");
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static String firstSheetPath(Map<String, byte[]> entries) {
        return entries.keySet().stream()
                .filter(name -> name.matches("xl/worksheets/sheet\\d+\\.xml"))
                .sorted(Comparator.comparingInt(XlsxSheetReader::sheetOrder))
                .findFirst()
                .orElseGet(() -> entries.keySet().stream()
                        .filter(name -> name.startsWith("xl/worksheets/") && name.endsWith(".xml"))
                        .sorted()
                        .findFirst()
                        .orElse(null));
    }

    private static int sheetOrder(String path) {
        String digits = path.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException exception) {
            return Integer.MAX_VALUE;
        }
    }

    private static List<String> readSharedStrings(byte[] content) throws XMLStreamException {
        List<String> result = new ArrayList<>();
        XMLStreamReader reader = newReader(content);
        StringBuilder current = null;
        int phoneticDepth = 0;
        try {
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String name = reader.getLocalName();
                    if ("si".equals(name)) {
                        current = new StringBuilder();
                    } else if ("rPh".equals(name)) {
                        phoneticDepth++;
                    } else if ("t".equals(name) && current != null && phoneticDepth == 0) {
                        current.append(reader.getElementText());
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    String name = reader.getLocalName();
                    if ("rPh".equals(name) && phoneticDepth > 0) {
                        phoneticDepth--;
                    } else if ("si".equals(name) && current != null) {
                        result.add(current.toString());
                        current = null;
                    }
                }
            }
        } finally {
            reader.close();
        }
        return result;
    }

    private static List<SheetRow> readSheet(byte[] content, List<String> sharedStrings) throws XMLStreamException {
        List<SheetRow> rows = new ArrayList<>();
        XMLStreamReader reader = newReader(content);
        List<String> cells = null;
        int rowNumber = 0;
        int nextColumn = 0;
        int cellColumn = -1;
        String cellType = null;
        String cellValue = null;
        StringBuilder inlineValue = null;
        int inlineDepth = 0;
        try {
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String name = reader.getLocalName();
                    if ("row".equals(name)) {
                        cells = new ArrayList<>();
                        nextColumn = 0;
                        rowNumber = intAttribute(reader, "r", rowNumber + 1);
                    } else if ("c".equals(name) && cells != null) {
                        cellColumn = columnIndex(reader.getAttributeValue(null, "r"), nextColumn);
                        cellType = reader.getAttributeValue(null, "t");
                        cellValue = null;
                        inlineValue = null;
                    } else if ("v".equals(name) && cells != null) {
                        cellValue = reader.getElementText();
                    } else if ("is".equals(name) && cells != null) {
                        inlineValue = new StringBuilder();
                        inlineDepth = 0;
                    } else if ("t".equals(name) && inlineValue != null && inlineDepth == 0) {
                        inlineValue.append(reader.getElementText());
                    } else if ("rPh".equals(name) && inlineValue != null) {
                        inlineDepth++;
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    String name = reader.getLocalName();
                    if ("rPh".equals(name) && inlineDepth > 0) {
                        inlineDepth--;
                    } else if ("c".equals(name) && cells != null) {
                        String value = cellValue(cellType, cellValue, inlineValue, sharedStrings);
                        putCell(cells, cellColumn, value);
                        nextColumn = Math.max(nextColumn, cellColumn + 1);
                        cellColumn = -1;
                        cellType = null;
                        cellValue = null;
                        inlineValue = null;
                    } else if ("row".equals(name) && cells != null) {
                        List<String> normalized = trimTrailingBlank(cells);
                        if (!isBlankRow(normalized)) {
                            rows.add(new SheetRow(rowNumber, normalized));
                        }
                        cells = null;
                    }
                }
            }
        } finally {
            reader.close();
        }
        return rows;
    }

    private static XMLStreamReader newReader(byte[] content) throws XMLStreamException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory.createXMLStreamReader(new ByteArrayInputStream(content));
    }

    private static String cellValue(String type, String value, StringBuilder inlineValue, List<String> sharedStrings) {
        if ("s".equals(type)) {
            if (value == null || value.isBlank()) {
                return "";
            }
            try {
                int index = Integer.parseInt(value.trim());
                return index >= 0 && index < sharedStrings.size() ? sharedStrings.get(index) : "";
            } catch (NumberFormatException exception) {
                return "";
            }
        }
        if ("inlineStr".equals(type) || inlineValue != null) {
            return inlineValue == null ? "" : inlineValue.toString();
        }
        if ("b".equals(type) && value != null) {
            return "1".equals(value.trim()) ? "TRUE" : "FALSE";
        }
        return normalizeNumeric(value);
    }

    private static String normalizeNumeric(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.matches("-?\\d+(?:\\.\\d+)?[eE][+-]?\\d+")) {
            try {
                return new BigDecimal(trimmed).stripTrailingZeros().toPlainString();
            } catch (NumberFormatException ignored) {
                return trimmed;
            }
        }
        if (trimmed.matches("-?\\d+\\.0+")) {
            return trimmed.substring(0, trimmed.indexOf('.'));
        }
        return trimmed;
    }

    private static void putCell(List<String> cells, int column, String value) {
        while (cells.size() <= column) {
            cells.add("");
        }
        cells.set(column, value == null ? "" : value.trim());
    }

    private static int columnIndex(String reference, int fallback) {
        if (reference == null || reference.isBlank()) {
            return Math.max(fallback, 0);
        }
        int index = 0;
        int letters = 0;
        for (int position = 0; position < reference.length(); position++) {
            char current = reference.charAt(position);
            if (current >= 'A' && current <= 'Z') {
                index = index * 26 + (current - 'A' + 1);
                letters++;
            } else if (current >= 'a' && current <= 'z') {
                index = index * 26 + (current - 'a' + 1);
                letters++;
            } else {
                break;
            }
        }
        return letters == 0 ? Math.max(fallback, 0) : index - 1;
    }

    private static int intAttribute(XMLStreamReader reader, String name, int fallback) {
        String value = reader.getAttributeValue(null, name);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private static List<String> trimTrailingBlank(List<String> cells) {
        int last = cells.size() - 1;
        while (last >= 0 && (cells.get(last) == null || cells.get(last).isBlank())) {
            last--;
        }
        return last < 0 ? List.of() : new ArrayList<>(cells.subList(0, last + 1));
    }

    private static boolean isBlankRow(List<String> cells) {
        return cells == null || cells.stream().allMatch(value -> value == null || value.isBlank());
    }

    public record SheetRow(int rowNumber, List<String> cells) {
    }
}
