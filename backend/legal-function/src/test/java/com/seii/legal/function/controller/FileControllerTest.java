package com.seii.legal.function.controller;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.FileAccessPolicy;
import com.seii.legal.rule.identity.IdentityRule;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileControllerTest {

    private final FileRepository files = mock(FileRepository.class);
    private final SessionRepository sessions = mock(SessionRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final IdentityRule identities = mock(IdentityRule.class);
    private final FileAccessPolicy accessPolicy = mock(FileAccessPolicy.class);
    private final AuthActionTemplate authTemplate = new AuthActionTemplate(sessions, accounts, identities);
    private final FileController controller = new FileController(files, authTemplate, accessPolicy);

    @Test
    void uploadRequiresValidCredential() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "sample.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));

        assertThrows(AuthException.class, () -> controller.upload("bad-cred", file, "DOCUMENT"));
    }

    @Test
    void uploadUsesAuthenticatedAccountIdAsUploader() {
        Account account = new Account("u1", "alice", "pw", "Alice", "课程组",
                AccountStatus.ENABLED,
                List.of(new Role("TASK_MANAGER", "任务管理者", SystemType.ANNOTATION)));
        when(sessions.findByCredential("cred-1")).thenReturn(Optional.of(
                new LoginUser("u1", SystemType.ANNOTATION, IdentityType.TASK_MANAGER,
                        "cred-1", LocalDateTime.now().plusHours(1))));
        when(accounts.findById("u1")).thenReturn(Optional.of(account));
        when(identities.isEnabled(account)).thenReturn(true);
        when(files.save(eq("sample.txt"), eq("txt"), any(byte[].class), eq("u1"), any(), eq("DOCUMENT")))
                .thenReturn("file-1");

        MockMultipartFile file = new MockMultipartFile(
                "file", "sample.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));

        AppResult<FileController.FileUploadResult> result = controller.upload("cred-1", file, "DOCUMENT");

        assertTrue(result.success());
        assertEquals("file-1", result.data().fileId());
        verify(files).save(eq("sample.txt"), eq("txt"), any(byte[].class), eq("u1"), any(), eq("DOCUMENT"));
    }

    @Test
    void downloadWithoutCredentialIsUnauthorized() {
        ResponseEntity<byte[]> response = controller.download(null, "file-1");

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    void downloadRequiresValidCredential() {
        assertThrows(AuthException.class, () -> controller.download("bad-cred", "file-1"));
    }

    @Test
    void downloadRejectsFilesOfOtherUsers() {
        stubSession("u1");
        when(files.find("file-2")).thenReturn(Optional.of(storedFile("file-2", "u2")));
        when(accessPolicy.canAccess(any(), any(), any())).thenReturn(false);

        ResponseEntity<byte[]> response = controller.download("cred-1", "file-2");

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    }

    @Test
    void downloadAllowsUploaderAndAddsNosniffHeader() {
        stubSession("u1");
        StoredFile file = storedFile("file-1", "u1");
        when(files.find("file-1")).thenReturn(Optional.of(file));
        when(accessPolicy.canAccess(any(), any(), any())).thenReturn(true);

        ResponseEntity<byte[]> response = controller.download("cred-1", "file-1");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), response.getBody());
        assertEquals("nosniff", response.getHeaders().getFirst("X-Content-Type-Options"));
        assertTrue(String.valueOf(response.getHeaders().getFirst("Content-Disposition"))
                .startsWith("attachment"));
    }

    private void stubSession(String accountId) {
        Account account = new Account(accountId, "alice", "pw", "Alice", "课程组",
                AccountStatus.ENABLED,
                List.of(new Role("TASK_MANAGER", "任务管理者", SystemType.ANNOTATION)));
        when(sessions.findByCredential("cred-1")).thenReturn(Optional.of(
                new LoginUser(accountId, SystemType.ANNOTATION, IdentityType.TASK_MANAGER,
                        "cred-1", LocalDateTime.now().plusHours(1))));
        when(accounts.findById(accountId)).thenReturn(Optional.of(account));
        when(identities.isEnabled(account)).thenReturn(true);
    }

    private static StoredFile storedFile(String fileId, String uploaderId) {
        return new StoredFile(fileId, "attachment.txt", "txt",
                "hello".getBytes(StandardCharsets.UTF_8), uploaderId,
                LocalDateTime.now(), "OTHER", null);
    }
}
