package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.function.dto.publicquery.GuideDocumentView;
import com.seii.legal.function.dto.publicquery.GuideThumbnailView;
import com.seii.legal.function.service.GuideDocumentService;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/guide")
public class GuideDocumentController {

    private final GuideDocumentService guideDocumentService;

    public GuideDocumentController(GuideDocumentService guideDocumentService) {
        this.guideDocumentService = guideDocumentService;
    }

    @GetMapping("/{version}/document")
    public AppResult<GuideDocumentView> document(
            @RequestHeader("Authorization") String credential,
            @PathVariable String version) {
        return guideDocumentService.preview(credential, version);
    }

    @GetMapping("/{version}/thumbnail")
    public AppResult<GuideThumbnailView> thumbnail(
            @RequestHeader("Authorization") String credential,
            @PathVariable String version) {
        return guideDocumentService.thumbnail(credential, version);
    }

    @GetMapping("/{version}/document/file")
    public ResponseEntity<byte[]> documentFile(
            @RequestHeader(value = "Authorization", required = false) String credential,
            @PathVariable String version) {
        if (credential == null || credential.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        AppResult<StoredFile> result = guideDocumentService.originalFile(credential, version);
        if (!result.success() || result.data() == null || result.data().content() == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        StoredFile file = result.data();
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline()
                                .filename(file.fileName() == null ? ("guide-" + version) : file.fileName(),
                                        StandardCharsets.UTF_8)
                                .build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(mediaType(file.format(), file.fileName()));
        if ("html".equalsIgnoreCase(mediaTypeName(file.format(), file.fileName()))) {
            builder.header("Content-Security-Policy", "sandbox");
        }
        return builder.body(file.content());
    }

    private static String mediaTypeName(String format, String fileName) {
        String value = format == null ? "" : format.trim().toLowerCase(Locale.ROOT);
        if (value.isBlank() && fileName != null) {
            int dot = fileName.lastIndexOf('.');
            value = dot >= 0 && dot < fileName.length() - 1
                    ? fileName.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        }
        return value;
    }

    private static MediaType mediaType(String format, String fileName) {
        return switch (mediaTypeName(format, fileName)) {
            case "pdf" -> MediaType.APPLICATION_PDF;
            case "html", "htm" -> MediaType.TEXT_HTML;
            case "txt", "md" -> MediaType.TEXT_PLAIN;
            case "png" -> MediaType.IMAGE_PNG;
            case "jpg", "jpeg" -> MediaType.IMAGE_JPEG;
            case "gif" -> MediaType.IMAGE_GIF;
            case "svg" -> MediaType.parseMediaType("image/svg+xml");
            case "docx" -> MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            case "xlsx" -> MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case "zip" -> MediaType.parseMediaType("application/zip");
            default -> MediaType.APPLICATION_OCTET_STREAM;
        };
    }
}
