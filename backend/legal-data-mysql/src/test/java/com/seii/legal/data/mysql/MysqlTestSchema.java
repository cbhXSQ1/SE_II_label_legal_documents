package com.seii.legal.data.mysql;

import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

final class MysqlTestSchema {
    private static DataSource source;

    static synchronized DataSource source() {
        if (source == null) {
            var db = new DriverManagerDataSource(System.getenv("LEGAL_TEST_JDBC_URL"),
                    System.getenv("LEGAL_TEST_DB_USER"), System.getenv("LEGAL_TEST_DB_PASSWORD"));
            JdbcTemplate jdbc = new JdbcTemplate(db);
            jdbc.execute((ConnectionCallback<Void>) connection -> {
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
            var scripts = new ResourceDatabasePopulator();
            for (String script : new String[]{"V001__rounds_and_submissions.sql", "V002__files_and_guides.sql",
                    "V003__annotation_versions.sql", "V004__teaching_tasks_and_exports.sql",
                    "V005__identity_documents_adjudication.sql", "V006__answer_items_and_timing.sql",
                    "V007__learning_record_first_read.sql", "V008__exercise_answers_published.sql",
                    "V009__import_fingerprint.sql", "V010__backfill_task_published_at.sql",
                    "V011__adjudication_decision_unique.sql", "V012__structured_guide_content.sql",
                    "V013__adjudication_reason.sql", "V014__task_workflow.sql",
                    "V015__document_archive.sql", "V016__expert_question_lifecycle.sql",
                    "V017__structured_adjudication.sql", "V019__round_diagram_roles.sql",
                    "V020__audit_indexes.sql", "V021__diagram_review_round.sql",
                    "V022__question_version_model.sql", "V023__single_document_task.sql",
                    "V024__reference_faq_documents.sql", "V025__guide_documents.sql",
                    "V026__ai_assistant.sql", "V027__unit_account_approval.sql",
                    "V028__collab_round_submission.sql", "V029__final_reviewer.sql",
                    "V030__annotation_ai_tracking.sql"}) {
                scripts.addScript(new ClassPathResource("db/mysql/" + script));
            }
            scripts.execute(db);
            source = db;
        }
        return source;
    }
}

