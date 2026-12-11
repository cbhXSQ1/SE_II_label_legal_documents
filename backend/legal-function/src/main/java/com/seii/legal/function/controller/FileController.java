package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.FileAccessPolicy;
import com.seii.legal.function.support.FileUploadValidator;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Locale;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/app/file")
public class FileController {

    private static final String DEFAULT_UPLOADER = "anonymous";

    private final FileRepository fileRepository;
    private final AuthActionTemplate authTemplate;
    private final FileAccessPolicy accessPolicy;

    public FileController(
            FileRepository fileRepository,
            AuthActionTemplate authTemplate,
            FileAccessPolicy accessPolicy) {
        this.fileRepository = fileRepository;
        this.authTemplate = authTemplate;
        this.accessPolicy = accessPolicy;
    }

    @PostMapping("/upload")
    public AppResult<FileUploadResult> upload(
            @RequestHeader("Authorization") String credential,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "type", required = false) String type) {
        return authTemplate.executeAuthenticated(credential, context -> {
            if (file == null) {
                return AppResult.fail("请选择要上传的文件");
            }
            if (file.isEmpty()) {
                return AppResult.fail(FileUploadValidator.EMPTY_CONTENT);
            }
            String fileName = fileName(file.getOriginalFilename());
            String format = format(fileName, file.getContentType());
            byte[] content;
            try {
                content = file.getBytes();
            } catch (IOException exception) {
                return AppResult.fail("文件读取失败");
            }
            String fileType = firstNonBlank(type, "OTHER");
            String invalid = FileUploadValidator.validateUpload(
                    fileType, fileName, file.getContentType(), content);
            if (invalid != null) {
                return AppResult.fail(invalid);
            }
            String uploader = firstNonBlank(context.user().accountId(), DEFAULT_UPLOADER);
            String fileId = fileRepository.save(fileName, format, content, uploader,
                    LocalDateTime.now(), fileType);
            return AppResult.ok(new FileUploadResult(fileId, fileName, format));
        });
    }

    @GetMapping("/{fileId}")
    public ResponseEntity<byte[]> download(
            @RequestHeader(value = "Authorization", required = false) String credential,
            @PathVariable String fileId) {
        if (credential == null || credential.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        AppResult<ResponseEntity<byte[]>> result = authTemplate.execute(
                credential, null, null, null, null, context -> {
                    StoredFile file = fileRepository.find(fileId).orElse(null);
                    if (file == null || file.content() == null) {
                        return AppResult.ok(ResponseEntity.notFound().build());
                    }
                    if (!accessPolicy.canAccess(context.user(), context.account(), file)) {
                        return AppResult.ok(ResponseEntity.status(HttpStatus.FORBIDDEN).build());
                    }
                    return AppResult.ok(ResponseEntity.ok()
                            .header(HttpHeaders.CONTENT_DISPOSITION,
                                    ContentDisposition.attachment()
                                            .filename(file.fileName(), StandardCharsets.UTF_8)
                                            .build().toString())
                            .header("X-Content-Type-Options", "nosniff")
                            .contentType(mediaType(file.format(), file.fileName()))
                            .body(file.content()));
                });
        if (!result.success() || result.data() == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return result.data();
    }

    private static MediaType mediaType(String format, String fileName) {
        String value = firstNonBlank(format, extension(fileName));
        if (value == null) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "zip" -> MediaType.parseMediaType("application/zip");
            case "json" -> MediaType.APPLICATION_JSON;
            case "tsv" -> MediaType.parseMediaType("text/tab-separated-values");
            case "csv" -> MediaType.parseMediaType("text/csv");
            case "png" -> MediaType.IMAGE_PNG;
            case "jpg", "jpeg" -> MediaType.IMAGE_JPEG;
            case "xlsx" -> MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case "xls" -> MediaType.parseMediaType("application/vnd.ms-excel");
            default -> MediaType.APPLICATION_OCTET_STREAM;
        };
    }

    private static String extension(String fileName) {
        if (fileName == null) {
            return null;
        }
        int dot = fileName.lastIndexOf('.');
        return dot >= 0 && dot < fileName.length() - 1 ? fileName.substring(dot + 1) : null;
    }

    private static String fileName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            return "upload";
        }
        String normalized = originalName.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String name = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        return name.isBlank() ? "upload" : name;
    }

    private static String format(String fileName, String contentType) {
        int dot = fileName.lastIndexOf('.');
        if (dot >= 0 && dot < fileName.length() - 1) {
            return fileName.substring(dot + 1).toLowerCase();
        }
        if (contentType != null && contentType.contains("/")) {
            return contentType.substring(contentType.indexOf('/') + 1).toLowerCase();
        }
        return "bin";
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    public record FileUploadResult(String fileId, String fileName, String format) {
    }
}
