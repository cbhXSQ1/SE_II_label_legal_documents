package com.seii.legal.function.support;

import java.util.Locale;
import java.util.Set;

/**
 * 上传文件校验：统一扩展名 / MIME 白名单、空文件与文件头（magic bytes）校验。
 * 供文件上传（FileController）、文书上传（DocumentAppService）、学习材料（TeacherAppService）复用。
 */
public final class FileUploadValidator {

    public static final String DOCUMENT_UNSUPPORTED = "仅支持 Word / PDF / 纯文本文件";
    public static final String FILE_UNSUPPORTED =
            "不支持该文件格式，仅支持 doc/docx/pdf/txt/md/zip/png/jpg/jpeg/svg";
    public static final String EMPTY_CONTENT = "文件内容为空";

    /** Word / PDF / 纯文本。 */
    public static final Set<String> DOCUMENT_EXTENSIONS =
            Set.of("doc", "docx", "pdf", "txt", "md", "csv");

    /** 学习材料 / 通用附件。 */
    public static final Set<String> MATERIAL_EXTENSIONS =
            Set.of("doc", "docx", "pdf", "txt", "md", "zip", "png", "jpg", "jpeg", "svg");

    private static final Set<String> SPREADSHEET_EXTENSIONS = Set.of("xlsx", "xls", "csv");
    private static final Set<String> ARCHIVE_EXTENSIONS = Set.of("zip");
    private static final Set<String> GUIDE_EXTENSIONS = Set.of("docx");

    /** 可执行文件 / 脚本类 MIME，一律拒绝。 */
    private static final Set<String> FORBIDDEN_MIME = Set.of(
            "application/x-msdownload",
            "application/x-msdos-program",
            "application/x-dosexec",
            "application/x-executable",
            "application/x-mach-binary",
            "application/vnd.microsoft.portable-executable",
            "application/x-msi",
            "application/x-bat",
            "application/x-sh",
            "application/x-shellscript",
            "application/x-powershell",
            "application/java-archive",
            "text/x-msdownload");

    private FileUploadValidator() {
    }

    /** 文书上传校验（扩展名 + 非空），不依赖 MIME；返回错误提示，合法返回 null。 */
    public static String validateDocument(String fileName, String format, byte[] content) {
        if (isEmpty(content)) {
            return EMPTY_CONTENT;
        }
        String extension = extensionOf(fileName, format);
        if (extension == null || !DOCUMENT_EXTENSIONS.contains(extension)) {
            return DOCUMENT_UNSUPPORTED;
        }
        return null;
    }

    /** 学习材料 / 通用附件校验（扩展名 + 非空）；返回错误提示，合法返回 null。 */
    public static String validateMaterial(String fileName, String format, byte[] content) {
        if (isEmpty(content)) {
            return EMPTY_CONTENT;
        }
        String extension = extensionOf(fileName, format);
        if (extension == null || !MATERIAL_EXTENSIONS.contains(extension)) {
            return FILE_UNSUPPORTED;
        }
        return null;
    }

    /**
     * 文件上传入口校验：按上传类型选择白名单，同时校验 MIME 与文件头。
     *
     * @param type        上传类型（DOCUMENT / MATERIAL / EXPORT_IMPORT / 具体扩展名等）
     * @param fileName    原始文件名
     * @param contentType 浏览器声明的 MIME，可为空
     * @param content     文件字节
     * @return 错误提示，合法返回 null
     */
    public static String validateUpload(
            String type, String fileName, String contentType, byte[] content) {
        String normalizedType = normalizeType(type);
        String unsupported = unsupportedMessage(normalizedType);
        if (isEmpty(content)) {
            return EMPTY_CONTENT;
        }
        if (isForbiddenContentType(contentType)) {
            return unsupported;
        }
        String extension = extensionOf(fileName);
        if (extension == null) {
            return unsupported;
        }
        Set<String> allowed = allowedExtensions(normalizedType);
        if (!allowed.contains(extension)) {
            return unsupported;
        }
        if (!matchesSignature(extension, content)) {
            return unsupported;
        }
        return null;
    }

    public static boolean isEmpty(byte[] content) {
        return content == null || content.length == 0;
    }

    public static String extensionOf(String fileName) {
        if (fileName == null) {
            return null;
        }
        String normalized = fileName.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String name = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return null;
        }
        return normalize(name.substring(dot + 1));
    }

    /** 优先取文件名扩展名，其次取 format 字段。 */
    public static String extensionOf(String fileName, String format) {
        String extension = extensionOf(fileName);
        return extension != null ? extension : normalize(format);
    }

    public static boolean isForbiddenContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return false;
        }
        String value = contentType.toLowerCase(Locale.ROOT);
        int semicolon = value.indexOf(';');
        if (semicolon >= 0) {
            value = value.substring(0, semicolon);
        }
        return FORBIDDEN_MIME.contains(value.trim());
    }

    /** 文件头校验：已知二进制格式必须匹配魔数，文本格式不得包含 NUL 等二进制内容。 */
    public static boolean matchesSignature(String extension, byte[] content) {
        if (extension == null || content == null) {
            return false;
        }
        return switch (extension) {
            case "pdf" -> startsWith(content, new int[]{'%', 'P', 'D', 'F'});
            case "docx", "zip", "xlsx" -> isZip(content);
            case "doc", "xls" -> isOle(content);
            case "png" -> startsWith(content,
                    new int[]{0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
            case "jpg", "jpeg" -> startsWith(content, new int[]{0xFF, 0xD8, 0xFF});
            case "txt", "md", "csv", "json", "svg" -> looksLikeText(content);
            default -> true;
        };
    }

    /** 允许中文等多字节编码，但拒绝含 NUL 或大量不可打印控制字符的二进制内容。 */
    public static boolean looksLikeText(byte[] content) {
        if (content == null) {
            return false;
        }
        int controls = 0;
        for (byte value : content) {
            int unsigned = value & 0xFF;
            if (unsigned == 0) {
                return false;
            }
            boolean printable = unsigned >= 0x20 || unsigned == '\t' || unsigned == '\n' || unsigned == '\r';
            if (!printable) {
                controls++;
            }
        }
        return controls * 100 <= Math.max(content.length, 1);
    }

    private static Set<String> allowedExtensions(String type) {
        return switch (type) {
            case "DOCUMENT" -> DOCUMENT_EXTENSIONS;
            case "MATERIAL" -> MATERIAL_EXTENSIONS;
            case "GUIDE" -> GUIDE_EXTENSIONS;
            case "XLSX", "XLS", "SPREADSHEET" -> SPREADSHEET_EXTENSIONS;
            case "EXPORT", "EXPORT_IMPORT", "ZIP" -> ARCHIVE_EXTENSIONS;
            default -> isKnownExtension(type) ? Set.of(type) : MATERIAL_EXTENSIONS;
        };
    }

    private static boolean isKnownExtension(String type) {
        return DOCUMENT_EXTENSIONS.contains(type) || MATERIAL_EXTENSIONS.contains(type)
                || SPREADSHEET_EXTENSIONS.contains(type) || "json".equals(type);
    }

    private static String unsupportedMessage(String type) {
        if ("DOCUMENT".equals(type)) {
            return DOCUMENT_UNSUPPORTED;
        }
        if ("GUIDE".equals(type)) {
            return "仅支持 Word（.docx）文件";
        }
        if ("XLSX".equals(type) || "XLS".equals(type)) {
            return "仅支持 Excel（.xlsx/.xls）文件";
        }
        if ("EXPORT".equals(type) || "EXPORT_IMPORT".equals(type) || "ZIP".equals(type)) {
            return "仅支持 ZIP（.zip）文件";
        }
        if (isKnownExtension(type)) {
            return "仅支持 ." + type + " 文件";
        }
        return FILE_UNSUPPORTED;
    }

    private static boolean isZip(byte[] content) {
        return content.length >= 4
                && content[0] == 0x50 && content[1] == 0x4B
                && (content[2] == 0x03 || content[2] == 0x05 || content[2] == 0x07)
                && (content[3] == 0x04 || content[3] == 0x06 || content[3] == 0x08);
    }

    private static boolean isOle(byte[] content) {
        return startsWith(content,
                new int[]{0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1});
    }

    private static boolean startsWith(byte[] content, int[] signature) {
        if (content.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if ((content[i] & 0xFF) != signature[i]) {
                return false;
            }
        }
        return true;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    /** 类型既可能是 DOCUMENT/MATERIAL 这类枚举值，也可能是 docx/xlsx 这类扩展名。 */
    private static String normalizeType(String type) {
        String value = type == null ? "" : type.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        return isKnownExtension(lower) ? lower : value.toUpperCase(Locale.ROOT);
    }
}
