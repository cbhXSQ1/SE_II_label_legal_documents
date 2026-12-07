package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.repository.FileRepository;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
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

    public FileController(FileRepository fileRepository) {
        this.fileRepository = fileRepository;
    }

    @PostMapping("/upload")
    public AppResult<FileUploadResult> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "type", required = false) String type,
            @RequestParam(value = "uploaderId", required = false) String uploaderId,
            @RequestHeader(value = "X-Account-Id", required = false) String accountIdHeader) {
        if (file == null || file.isEmpty()) {
            return AppResult.fail("请选择要上传的文件");
        }
        String fileName = fileName(file.getOriginalFilename());
        String format = format(fileName, file.getContentType());
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException exception) {
            return AppResult.fail("文件读取失败");
        }
        String uploader = firstNonBlank(uploaderId, accountIdHeader, DEFAULT_UPLOADER);
        String fileType = firstNonBlank(type, "OTHER");
        String fileId = fileRepository.save(fileName, format, content, uploader,
                LocalDateTime.now(), fileType);
        return AppResult.ok(new FileUploadResult(fileId, fileName, format));
    }

    @GetMapping("/{fileId}")
    public ResponseEntity<byte[]> download(@PathVariable String fileId) {
        StoredFile file = fileRepository.find(fileId).orElse(null);
        if (file == null || file.content() == null) {
            return ResponseEntity.notFound().build();
        }
        String encoded = URLEncoder.encode(file.fileName(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(encoded).build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(file.content());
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
