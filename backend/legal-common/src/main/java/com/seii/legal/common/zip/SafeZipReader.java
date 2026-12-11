package com.seii.legal.common.zip;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 带解压上限的 ZIP 读取器，用于导入类接口抵御 ZIP 炸弹。
 *
 * <p>所有导入入口（导出包、XLSX、DOCX）都必须经过本类读取：单条目、总解压量、
 * 条目数和压缩比任一超限即抛出 {@link LimitExceededException}，不再继续解压。</p>
 */
public final class SafeZipReader {

    /** 单条目解压后上限：100MB。 */
    public static final long MAX_ENTRY_BYTES = 100L * 1024 * 1024;
    /** 全部条目解压后总量上限：200MB。 */
    public static final long MAX_TOTAL_BYTES = 200L * 1024 * 1024;
    /** 条目数上限：2000。 */
    public static final int MAX_ENTRIES = 2000;
    /** 压缩比上限：解压字节 / 压缩字节，超过视为压缩炸弹。 */
    public static final long MAX_COMPRESSION_RATIO = 200L;
    /** 统一的超限提示；不暴露具体阈值，避免为攻击者提供探测信息。 */
    public static final String LIMIT_MESSAGE = "压缩包过大或疑似压缩炸弹，已拒绝解析";

    private SafeZipReader() {
    }

    /** 解压全部非目录条目；超过上限时抛出 {@link LimitExceededException}。 */
    public static Map<String, byte[]> readAll(byte[] content) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        CountingInputStream counting = new CountingInputStream(new ByteArrayInputStream(content));
        try (ZipInputStream zip = new ZipInputStream(counting, StandardCharsets.UTF_8)) {
            ZipEntry entry;
            long total = 0;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    zip.closeEntry();
                    continue;
                }
                if (entries.size() >= MAX_ENTRIES) {
                    throw new LimitExceededException();
                }
                rejectDeclaredOversize(entry);
                long compressedStart = counting.count;
                byte[] bytes = readLimited(zip, MAX_ENTRY_BYTES);
                checkRatio(bytes.length, counting.count - compressedStart);
                total += bytes.length;
                if (total > MAX_TOTAL_BYTES) {
                    throw new LimitExceededException();
                }
                entries.put(entry.getName(), bytes);
                zip.closeEntry();
            }
        }
        return entries;
    }

    /**
     * 只读取指定条目，其余条目不驻留内存；命中条目仍受单条目与压缩比限制。
     * 返回 {@code null} 表示压缩包中不存在该条目。
     */
    public static byte[] readEntry(byte[] content, String name) throws IOException {
        CountingInputStream counting = new CountingInputStream(new ByteArrayInputStream(content));
        try (ZipInputStream zip = new ZipInputStream(counting, StandardCharsets.UTF_8)) {
            ZipEntry entry;
            int count = 0;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    zip.closeEntry();
                    continue;
                }
                if (++count > MAX_ENTRIES) {
                    throw new LimitExceededException();
                }
                if (!name.equals(entry.getName())) {
                    zip.closeEntry();
                    continue;
                }
                rejectDeclaredOversize(entry);
                long compressedStart = counting.count;
                byte[] bytes = readLimited(zip, MAX_ENTRY_BYTES);
                checkRatio(bytes.length, counting.count - compressedStart);
                return bytes;
            }
        }
        return null;
    }

    private static void rejectDeclaredOversize(ZipEntry entry) throws LimitExceededException {
        long declared = entry.getSize();
        if (declared > MAX_ENTRY_BYTES) {
            throw new LimitExceededException();
        }
    }

    private static void checkRatio(long uncompressed, long compressed) throws LimitExceededException {
        if (uncompressed <= 0) {
            return;
        }
        long effectiveCompressed = Math.max(compressed, 1);
        if (uncompressed > effectiveCompressed * MAX_COMPRESSION_RATIO) {
            throw new LimitExceededException();
        }
    }

    private static byte[] readLimited(ZipInputStream zip, long limit) throws IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = zip.read(buffer)) >= 0) {
            total += read;
            if (total > limit) {
                throw new LimitExceededException();
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    /** 解压超限或疑似压缩炸弹。 */
    public static final class LimitExceededException extends IOException {
        public LimitExceededException() {
            super(LIMIT_MESSAGE);
        }
    }

    /** 记录底层压缩流已消费的字节数，用于估算条目压缩比。 */
    private static final class CountingInputStream extends FilterInputStream {
        private long count;

        private CountingInputStream(InputStream input) {
            super(input);
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value != -1) {
                count++;
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (read > 0) {
                count += read;
            }
            return read;
        }
    }
}
