package com.seii.legal.function.support;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.rule.identity.IdentityRule;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthActionTemplateTest {

    private final SessionRepository sessions = mock(SessionRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final IdentityRule identities = mock(IdentityRule.class);
    private final AuthActionTemplate template = new AuthActionTemplate(sessions, accounts, identities);

    @Test
    void blankCredentialIsRejectedBeforeLookup() {
        assertThrows(AuthException.class,
                () -> template.executeAuthenticated(" ", context -> AppResult.ok("unused")));
    }

    @Test
    void missingIdentityReturnsForbiddenInsteadOfThrowing() {
        Account account = account();
        when(sessions.findByCredential("cred")).thenReturn(Optional.of(
                new LoginUser("u1", null, null, "cred", LocalDateTime.now().plusHours(1))));
        when(accounts.findById("u1")).thenReturn(Optional.of(account));
        when(identities.isEnabled(account)).thenReturn(true);

        AppResult<String> result = template.execute("cred", Set.of(IdentityType.ANNOTATOR),
                null, null, "当前身份无权执行该操作", context -> AppResult.ok("unused"));

        assertFalse(result.success());
        assertEquals("当前身份无权执行该操作", result.message());
    }

    @Test
    void authorizedIdentityRunsActionWithScope() {
        Account account = account();
        when(sessions.findByCredential("cred")).thenReturn(Optional.of(
                new LoginUser("u1", SystemType.ANNOTATION, IdentityType.ANNOTATOR,
                        "cred", LocalDateTime.now().plusHours(1))));
        when(accounts.findById("u1")).thenReturn(Optional.of(account));
        when(identities.isEnabled(account)).thenReturn(true);
        when(identities.hasRole(account, IdentityType.ANNOTATOR)).thenReturn(true);

        AtomicBoolean called = new AtomicBoolean();
        AppResult<String> result = template.execute("cred", Set.of(IdentityType.ANNOTATOR),
                null, null, "forbidden", context -> {
                    called.set(true);
                    return AppResult.ok("ok");
                });

        assertTrue(result.success());
        assertTrue(called.get());
    }

    private static Account account() {
        return new Account("u1", "alice", "pw", "Alice", "课程组",
                AccountStatus.ENABLED,
                List.of(new com.seii.legal.data.entity.Role(
                        "ANNOTATOR", "标注员", com.seii.legal.common.enums.SystemType.ANNOTATION)));
    }
}
