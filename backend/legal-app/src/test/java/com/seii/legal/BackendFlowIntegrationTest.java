package com.seii.legal;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.ApplicationRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.function.dto.LoginCommand;
import com.seii.legal.function.dto.SessionView;
import com.seii.legal.function.service.AuthAppService;
import com.seii.legal.rule.identity.IdentityRule;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = LegalApplication.class, properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration"
})
@Import(BackendFlowIntegrationTest.MockInfrastructure.class)
class BackendFlowIntegrationTest {

    @MockBean
    private AccountRepository accountRepository;
    @MockBean
    private SessionRepository sessionRepository;
    @MockBean
    private ApplicationRepository applicationRepository;

    @Autowired
    private AuthAppService authAppService;

    @Autowired
    private IdentityRule identityRule;

    @Test
    void applicationContextWiresFunctionAndRuleLayers() {
        Account account = new Account("u1", "alice", "pw", "Alice", "课程组",
                AccountStatus.ENABLED,
                List.of(new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION)));
        when(accountRepository.findByAccount("alice")).thenReturn(Optional.of(account));
        when(accountRepository.findById("u1")).thenReturn(Optional.of(account));
        when(sessionRepository.save(any())).thenReturn("cred-1");

        AppResult<SessionView> result = authAppService.login(new LoginCommand("alice", "pw"));

        assertTrue(result.success());
        assertNotNull(result.data().credential());
        assertTrue(identityRule.hasRole(account, IdentityType.ANNOTATOR));
    }

    @TestConfiguration
    static class MockInfrastructure {
        @Bean
        JdbcTemplate jdbcTemplate() {
            return Mockito.mock(JdbcTemplate.class);
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return new PlatformTransactionManager() {
                @Override
                public org.springframework.transaction.TransactionStatus getTransaction(
                        org.springframework.transaction.TransactionDefinition definition) {
                    return new SimpleTransactionStatus();
                }

                @Override
                public void commit(org.springframework.transaction.TransactionStatus status) {
                }

                @Override
                public void rollback(org.springframework.transaction.TransactionStatus status) {
                }
            };
        }
    }
}
