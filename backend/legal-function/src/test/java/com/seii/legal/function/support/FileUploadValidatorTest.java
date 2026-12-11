package com.seii.legal.function.support;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileUploadValidatorTest {

    private static final byte[] TEXT = "本院认为，合同自成立时生效。".getBytes(StandardCharsets.UTF_8);
    private static final byte[] PDF = "%PDF-1.7\n1 0 obj\n".getBytes(StandardCharsets.UTF_8);
    private static final byte[] DOCX = {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x06, 0x00};
    private static final byte[] ZIP = {0x50, 0x4B, 0x03, 0x04, 0x00, 0x00};
    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    @Test
    void documentAllowsWordPdfAndPlainText() {
        assertNull(FileUploadValidator.validateDocument("判决书.pdf", "pdf", PDF));
        assertNull(FileUploadValidator.validateDocument("案例.docx", "docx", DOCX));
        assertNull(FileUploadValidator.validateDocument("判决书.doc", "doc", TEXT));
        assertNull(FileUploadValidator.validateDocument("说明.txt", "txt", TEXT));
        assertNull(FileUploadValidator.validateDocument("笔记.md", "md", TEXT));
        assertNull(FileUploadValidator.validateDocument("名单.csv", "csv", TEXT));
    }

    @Test
    void documentRejectsExecutableAndUnknownExtensions() {
        assertEquals(FileUploadValidator.DOCUMENT_UNSUPPORTED,
                FileUploadValidator.validateDocument("病毒.exe", "exe", TEXT));
        assertEquals(FileUploadValidator.DOCUMENT_UNSUPPORTED,
                FileUploadValidator.validateDocument("脚本.bat", "bat", TEXT));
        assertEquals(FileUploadValidator.DOCUMENT_UNSUPPORTED,
                FileUploadValidator.validateDocument("无扩展名", null, TEXT));
    }

    @Test
    void documentRejectsEmptyContent() {
        assertEquals(FileUploadValidator.EMPTY_CONTENT,
                FileUploadValidator.validateDocument("判决书.pdf", "pdf", new byte[0]));
        assertEquals(FileUploadValidator.EMPTY_CONTENT,
                FileUploadValidator.validateDocument("判决书.pdf", "pdf", null));
    }

    @Test
    void fileUploadRejectsExecutableAndUnknownFormats() {
        assertEquals(FileUploadValidator.FILE_UNSUPPORTED, FileUploadValidator.validateUpload(
                "MATERIAL", "payload.exe", "application/octet-stream", TEXT));
        assertEquals(FileUploadValidator.FILE_UNSUPPORTED, FileUploadValidator.validateUpload(
                "MATERIAL", "payload.bin", "application/octet-stream", TEXT));
        assertEquals(FileUploadValidator.FILE_UNSUPPORTED, FileUploadValidator.validateUpload(
                "MATERIAL", "payload.sh", "application/x-sh", TEXT));
        assertEquals(FileUploadValidator.FILE_UNSUPPORTED, FileUploadValidator.validateUpload(
                "OTHER", "payload.exe", "application/octet-stream", TEXT));
        assertEquals(FileUploadValidator.DOCUMENT_UNSUPPORTED, FileUploadValidator.validateUpload(
                "DOCUMENT", "病毒.exe", "application/x-msdownload", TEXT));
    }

    @Test
    void fileUploadRejectsFakePdfAndBinaryDisguisedAsText() {
        byte[] binary = {(byte) 0x4D, 0x5A, 0x00, 0x01, 0x02, 0x03};
        assertEquals(FileUploadValidator.DOCUMENT_UNSUPPORTED, FileUploadValidator.validateUpload(
                "DOCUMENT", "report.pdf", "application/pdf", binary));
        assertEquals(FileUploadValidator.DOCUMENT_UNSUPPORTED, FileUploadValidator.validateUpload(
                "DOCUMENT", "notes.txt", "text/plain", binary));
        assertEquals(FileUploadValidator.DOCUMENT_UNSUPPORTED, FileUploadValidator.validateUpload(
                "DOCUMENT", "report.docx", "application/octet-stream", TEXT));
    }

    @Test
    void fileUploadRejectsEmptyFileAtAnyLayer() {
        assertEquals(FileUploadValidator.EMPTY_CONTENT, FileUploadValidator.validateUpload(
                "DOCUMENT", "判决书.pdf", "application/pdf", new byte[0]));
        assertEquals(FileUploadValidator.EMPTY_CONTENT, FileUploadValidator.validateUpload(
                "MATERIAL", "讲义.pdf", "application/pdf", null));
        assertEquals(FileUploadValidator.EMPTY_CONTENT, FileUploadValidator.validateMaterial(
                "讲义.pdf", "pdf", new byte[0]));
    }

    @Test
    void fileUploadAcceptsDocumentAndMaterialFormats() {
        assertNull(FileUploadValidator.validateUpload(
                "DOCUMENT", "判决书.pdf", "application/pdf", PDF));
        assertNull(FileUploadValidator.validateUpload(
                "DOCUMENT", "案例.DOCX", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", DOCX));
        assertNull(FileUploadValidator.validateUpload(
                "DOCUMENT", "说明.txt", "text/plain", TEXT));
        assertNull(FileUploadValidator.validateUpload(
                "MATERIAL", "讲义.zip", "application/zip", ZIP));
        assertNull(FileUploadValidator.validateUpload(
                "MATERIAL", "插图.png", "image/png", PNG));
        // SVG 可携带脚本，必须从通用上传白名单移除。
        assertEquals(FileUploadValidator.FILE_UNSUPPORTED, FileUploadValidator.validateUpload(
                "MATERIAL", "插图.svg", "image/svg+xml",
                "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void materialRejectsExecutableButAllowsDocumentFormats() {
        assertEquals(FileUploadValidator.FILE_UNSUPPORTED, FileUploadValidator.validateMaterial(
                "virus.exe", "exe", TEXT));
        assertNull(FileUploadValidator.validateMaterial("讲义.pdf", "pdf", PDF));
        assertNull(FileUploadValidator.validateMaterial("讲义.docx", "docx", DOCX));
        assertNull(FileUploadValidator.validateMaterial("附件.zip", "zip", ZIP));
    }

    @Test
    void extensionIsCaseInsensitiveAndMimeListIsCaseInsensitive() {
        assertEquals("pdf", FileUploadValidator.extensionOf("REPORT.PDF"));
        assertEquals("pdf", FileUploadValidator.extensionOf("C:\\docs\\REPORT.PDF"));
        assertTrue(FileUploadValidator.isForbiddenContentType("Application/X-MSDownload"));
    }
}
