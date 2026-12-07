package com.seii.legal.data.mysql;

import javax.sql.DataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

final class MysqlTestSchema {
    private static DataSource source;

    static synchronized DataSource source() {
        if (source == null) {
            var db = new DriverManagerDataSource(System.getenv("LEGAL_TEST_JDBC_URL"),
                    System.getenv("LEGAL_TEST_DB_USER"), System.getenv("LEGAL_TEST_DB_PASSWORD"));
            var scripts = new ResourceDatabasePopulator();
            for (String script : new String[]{"V001__rounds_and_submissions.sql", "V002__files_and_guides.sql",
                    "V003__annotation_versions.sql", "V004__teaching_tasks_and_exports.sql",
                    "V005__identity_documents_adjudication.sql"}) {
                scripts.addScript(new ClassPathResource("db/mysql/" + script));
            }
            scripts.execute(db);
            source = db;
        }
        return source;
    }
}
