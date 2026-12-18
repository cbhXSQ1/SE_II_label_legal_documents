package com.seii.legal;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.function.dto.LoginCommand;
import com.seii.legal.function.dto.SessionView;
import com.seii.legal.function.service.AuthAppService;
import com.seii.legal.rule.identity.IdentityRule;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(classes = LegalApplication.class)
@EnabledIfEnvironmentVariable(named = "LEGAL_TEST_JDBC_URL", matches = ".+")
class BackendFlowIntegrationTest {

    private static final String[] MIGRATIONS = {
            "V001__rounds_and_submissions.sql",
            "V002__files_and_guides.sql",
            "V003__annotation_versions.sql",
            "V004__teaching_tasks_and_exports.sql",
            "V005__identity_documents_adjudication.sql",
            "V006__answer_items_and_timing.sql",
            "V007__learning_record_first_read.sql",
            "V008__exercise_answers_published.sql",
            "V009__import_fingerprint.sql",
            "V010__backfill_task_published_at.sql",
            "V011__adjudication_decision_unique.sql",
            "V012__structured_guide_content.sql",
            "V013__adjudication_reason.sql",
            "V014__task_workflow.sql",
            "V015__document_archive.sql",
            "V016__expert_question_lifecycle.sql",
            "V017__structured_adjudication.sql",
            "V019__round_diagram_roles.sql",
            "V020__audit_indexes.sql",
            "V021__diagram_review_round.sql",
            "V022__question_version_model.sql",
            "V023__single_document_task.sql",
            "V024__reference_faq_documents.sql",
            "V025__guide_documents.sql",
            "V026__ai_assistant.sql",
            "V027__unit_account_approval.sql",
            "V028__collab_round_submission.sql",
            "V029__final_reviewer.sql",
            "V030__annotation_ai_tracking.sql"
    };

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private AuthAppService authAppService;

    @Autowired
    private IdentityRule identityRule;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("LEGAL_TEST_JDBC_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("LEGAL_TEST_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("LEGAL_TEST_DB_PASSWORD"));
    }

    @BeforeEach
    void resetDatabase() {
        jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET FOREIGN_KEY_CHECKS=0");
                List<String> tables = new ArrayList<>();
                try (ResultSet result = statement.executeQuery("SHOW TABLES")) {
                    while (result.next()) {
                        tables.add(result.getString(1));
                    }
                }
                for (String table : tables) {
                    statement.execute("DROP TABLE IF EXISTS `" + table.replace("`", "``") + "`");
                }
                statement.execute("SET FOREIGN_KEY_CHECKS=1");
            }
            return null;
        });
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        for (String migration : MIGRATIONS) {
            populator.addScript(new ClassPathResource("db/mysql/" + migration));
        }
        populator.execute(jdbcTemplate.getDataSource());

        accountRepository.save(new Account(null, "alice", "pw", "Alice", "课程组",
                AccountStatus.ENABLED,
                List.of(new Role("ANNOTATOR", "标注员", SystemType.ANNOTATION))));
    }

    @Test
    void loginUsesRealRepositoriesAndRules() {
        AppResult<SessionView> result = authAppService.login(new LoginCommand("alice", "pw"));

        assertTrue(result.success());
        assertNotNull(result.data().credential());
        assertTrue(identityRule.hasRole(
                accountRepository.findByAccount("alice").orElseThrow(), IdentityType.ANNOTATOR));
    }
}
