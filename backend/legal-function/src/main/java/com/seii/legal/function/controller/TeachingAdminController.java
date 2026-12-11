package com.seii.legal.function.controller;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.teachingadmin.AccountQuery;
import com.seii.legal.function.dto.teachingadmin.AccountView;
import com.seii.legal.function.dto.teachingadmin.ApplicationQuery;
import com.seii.legal.function.dto.teachingadmin.ApplicationView;
import com.seii.legal.function.dto.teachingadmin.ClassQuery;
import com.seii.legal.function.dto.teachingadmin.ClassView;
import com.seii.legal.function.dto.teachingadmin.ClassMembersView;
import com.seii.legal.function.dto.teachingadmin.ImportCommand;
import com.seii.legal.function.dto.teachingadmin.ImportPreviewResult;
import com.seii.legal.function.dto.teachingadmin.ImportResult;
import com.seii.legal.function.dto.teachingadmin.ImportResultView;
import com.seii.legal.function.dto.teachingadmin.ReviewCommand;
import com.seii.legal.function.dto.teachingadmin.ResetPasswordCommand;
import com.seii.legal.function.dto.teachingadmin.ResetPasswordResult;
import com.seii.legal.function.dto.teachingadmin.ProvisionedAccountResult;
import com.seii.legal.function.service.TeachingAdminAppService;
import com.seii.legal.function.support.TeachingImportTemplate;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/teaching-admin")
public class TeachingAdminController {

    private final TeachingAdminAppService teachingAdminAppService;

    public TeachingAdminController(TeachingAdminAppService teachingAdminAppService) {
        this.teachingAdminAppService = teachingAdminAppService;
    }

    @PostMapping("/import")
    public AppResult<ImportResult> importClasses(
            @RequestHeader("Authorization") String credential,
            @RequestBody ImportCommand command) {
        return teachingAdminAppService.importClasses(credential, command);
    }

    @PostMapping("/import/preview")
    public AppResult<ImportPreviewResult> previewImport(
            @RequestHeader("Authorization") String credential,
            @RequestBody ImportCommand command) {
        return teachingAdminAppService.previewImport(credential, command);
    }

    @GetMapping("/import/template")
    public ResponseEntity<byte[]> importTemplate() {
        byte[] content = teachingAdminAppService.importTemplate();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(TeachingImportTemplate.FILE_NAME, StandardCharsets.UTF_8)
                        .build()
                        .toString())
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(content);
    }

    @GetMapping("/import/{id}/result")
    public AppResult<ImportResultView> importResult(
            @RequestHeader("Authorization") String credential,
            @PathVariable("id") String importId) {
        return teachingAdminAppService.importResult(credential, importId);
    }

    @GetMapping("/classes")
    public AppResult<PageResult<ClassView>> classes(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String term,
            @RequestParam(required = false) String teacherId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return teachingAdminAppService.listClasses(credential, new ClassQuery(term, teacherId, page, size));
    }

    @GetMapping("/classes/{id}/members")
    public AppResult<ClassMembersView> classMembers(
            @RequestHeader("Authorization") String credential,
            @PathVariable("id") String classId) {
        return teachingAdminAppService.classMembers(credential, classId);
    }

    @GetMapping("/accounts")
    public AppResult<PageResult<AccountView>> accounts(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String classId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return teachingAdminAppService.listAccounts(credential,
                new AccountQuery(classId, status, keyword, page, size));
    }

    @PostMapping("/accounts/reset-password")
    public AppResult<ResetPasswordResult> resetPassword(
            @RequestHeader("Authorization") String credential,
            @RequestBody ResetPasswordCommand command) {
        return teachingAdminAppService.resetStudentPassword(credential, command);
    }

    @PostMapping("/accounts/{id}/reset-password")
    public AppResult<ResetPasswordResult> resetPasswordById(
            @RequestHeader("Authorization") String credential,
            @PathVariable("id") String accountId) {
        return teachingAdminAppService.resetStudentPassword(credential,
                new ResetPasswordCommand(accountId));
    }

    @GetMapping("/applications")
    public AppResult<PageResult<ApplicationView>> applications(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return teachingAdminAppService.listApplications(credential, new ApplicationQuery(status, page, size));
    }

    @PostMapping("/applications/review")
    public AppResult<ProvisionedAccountResult> review(
            @RequestHeader("Authorization") String credential,
            @RequestBody ReviewCommand command) {
        return teachingAdminAppService.reviewApplication(credential, command);
    }
}
