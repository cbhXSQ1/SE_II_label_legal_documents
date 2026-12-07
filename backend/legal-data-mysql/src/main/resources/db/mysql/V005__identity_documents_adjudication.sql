CREATE TABLE user_account (
    account_id VARCHAR(64) NOT NULL,
    login_name VARCHAR(191) NOT NULL,
    password_hash LONGTEXT,
    name LONGTEXT,
    unit LONGTEXT,
    status VARCHAR(32) NOT NULL,
    roles JSON NOT NULL,
    updated_by VARCHAR(64),
    updated_at DATETIME(6),
    UNIQUE (login_name),
    PRIMARY KEY (account_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE account_change_log (
    account_id VARCHAR(64),
    before_roles JSON,
    after_roles JSON,
    before_status VARCHAR(32),
    after_status VARCHAR(32),
    operator_id VARCHAR(64),
    changed_at DATETIME(6),
    log_id BIGINT AUTO_INCREMENT,
    FOREIGN KEY (account_id) REFERENCES user_account(account_id),
    PRIMARY KEY (log_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE account_application (
    application_id VARCHAR(64) NOT NULL,
    login_name VARCHAR(191),
    password_hash LONGTEXT,
    name LONGTEXT,
    unit LONGTEXT,
    system_type VARCHAR(32),
    identity_type VARCHAR(32),
    status VARCHAR(32) NOT NULL,
    applied_at DATETIME(6),
    approver_id VARCHAR(64),
    approved_at DATETIME(6),
    note LONGTEXT,
    KEY ix_pending (status,system_type,applied_at),
    PRIMARY KEY (application_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE approval_record (
    approval_id VARCHAR(64) NOT NULL,
    application_id VARCHAR(64),
    action LONGTEXT,
    operator_id VARCHAR(64),
    changed_at DATETIME(6),
    note LONGTEXT,
    FOREIGN KEY (application_id) REFERENCES account_application(application_id),
    PRIMARY KEY (approval_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE legal_document (
    document_id VARCHAR(64) NOT NULL,
    title LONGTEXT,
    case_no VARCHAR(191),
    document_type LONGTEXT,
    content LONGTEXT,
    file_id VARCHAR(64),
    uploader_id VARCHAR(64),
    uploaded_at DATETIME(6),
    scope LONGTEXT,
    source_system VARCHAR(32) NOT NULL,
    reason_text LONGTEXT,
    annotation_range LONGTEXT,
    name_key BINARY(32) GENERATED ALWAYS AS (IF(case_no IS NULL,UNHEX(SHA2(title,256)),NULL)) STORED,
    UNIQUE (case_no),
    UNIQUE (name_key),
    FOREIGN KEY (file_id) REFERENCES stored_file(file_id),
    PRIMARY KEY (document_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE document_case (
    case_no VARCHAR(191),
    case_name LONGTEXT,
    court LONGTEXT,
    court_level VARCHAR(64),
    trial VARCHAR(64),
    judgment_date VARCHAR(64),
    nature VARCHAR(255),
    cause LONGTEXT,
    result_type VARCHAR(64),
    case_type VARCHAR(64),
    publish_date VARCHAR(64),
    storage_no VARCHAR(128),
    related_laws LONGTEXT,
    judge_points LONGTEXT,
    judge_gist LONGTEXT,
    judge LONGTEXT,
    parties LONGTEXT,
    filing_date LONGTEXT,
    extra LONGTEXT,
    document_id VARCHAR(64) NOT NULL,
    auto_parsed BOOLEAN NOT NULL,
    manual_edited BOOLEAN NOT NULL,
    operator_id VARCHAR(64),
    updated_at DATETIME(6),
    FOREIGN KEY (document_id) REFERENCES legal_document(document_id),
    PRIMARY KEY (document_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE teaching_class (
    class_id VARCHAR(64) NOT NULL,
    class_code VARCHAR(191) NOT NULL,
    name LONGTEXT,
    teacher_id VARCHAR(64),
    term VARCHAR(191),
    created_at DATETIME(6),
    UNIQUE (class_code),
    KEY ix_teacher (teacher_id,term),
    PRIMARY KEY (class_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE class_membership (
    class_id VARCHAR(64) NOT NULL,
    student_id VARCHAR(64) NOT NULL,
    student_no VARCHAR(191),
    joined_at DATETIME(6) NOT NULL,
    status VARCHAR(191),
    membership_id BIGINT AUTO_INCREMENT,
    left_at DATETIME(6),
    current_student VARCHAR(64) GENERATED ALWAYS AS (IF(left_at IS NULL,student_id,NULL)) STORED,
    UNIQUE (current_student),
    KEY ix_class_members (class_id,left_at),
    FOREIGN KEY (class_id) REFERENCES teaching_class(class_id),
    FOREIGN KEY (student_id) REFERENCES user_account(account_id),
    PRIMARY KEY (membership_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE class_import (
    import_id VARCHAR(64) NOT NULL,
    operator_id VARCHAR(64),
    imported_at DATETIME(6),
    class_count INT,
    student_count INT,
    failures JSON,
    file_id VARCHAR(64),
    result_file_id VARCHAR(64),
    PRIMARY KEY (import_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE expert_question (
    question_id VARCHAR(64) NOT NULL,
    task_id VARCHAR(64),
    document_id VARCHAR(64),
    conflict_id VARCHAR(64),
    expert_id VARCHAR(64),
    content LONGTEXT,
    status VARCHAR(32) NOT NULL,
    asked_at DATETIME(6),
    replied_at DATETIME(6),
    KEY ix_expert_inbox (expert_id,status,asked_at),
    PRIMARY KEY (question_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE expert_reply (
    reply_id VARCHAR(64) NOT NULL,
    question_id VARCHAR(64),
    expert_id VARCHAR(64),
    content LONGTEXT,
    replied_at DATETIME(6),
    FOREIGN KEY (question_id) REFERENCES expert_question(question_id),
    PRIMARY KEY (reply_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE diagram_review (
    review_id VARCHAR(64) NOT NULL,
    task_id VARCHAR(64),
    document_id VARCHAR(64),
    diagram_id VARCHAR(64),
    reviewer_id VARCHAR(64),
    reviewed_at DATETIME(6),
    outcome LONGTEXT,
    errors JSON,
    KEY ix_review_document (task_id,document_id),
    FOREIGN KEY (diagram_id) REFERENCES annotation_diagram(diagram_id),
    PRIMARY KEY (review_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE adjudication_decision (
    decision_id VARCHAR(64) NOT NULL,
    task_id VARCHAR(64),
    document_id VARCHAR(64),
    round_type VARCHAR(32) NOT NULL,
    round_id VARCHAR(64) NOT NULL,
    conflict_id VARCHAR(64),
    difference_type LONGTEXT,
    difference_object LONGTEXT,
    value_a LONGTEXT,
    value_b LONGTEXT,
    decision_method LONGTEXT,
    outcome LONGTEXT,
    arbiter_id VARCHAR(64),
    decided_at DATETIME(6),
    element_version_id VARCHAR(64),
    relation_version_id VARCHAR(64),
    diagram_id VARCHAR(64),
    expert_reply_id VARCHAR(64),
    KEY ix_decision_round (round_id,conflict_id),
    FOREIGN KEY (round_id) REFERENCES task_round(round_id),
    FOREIGN KEY (element_version_id) REFERENCES element_version(version_id),
    FOREIGN KEY (relation_version_id) REFERENCES relation_version(version_id),
    FOREIGN KEY (diagram_id) REFERENCES annotation_diagram(diagram_id),
    FOREIGN KEY (expert_reply_id) REFERENCES expert_reply(reply_id),
    PRIMARY KEY (decision_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE final_version (
    final_version_id VARCHAR(64) NOT NULL,
    task_id VARCHAR(64),
    document_id VARCHAR(64),
    round_id VARCHAR(64) NOT NULL,
    version_type VARCHAR(32) NOT NULL,
    cut_version_id VARCHAR(64),
    element_version_id VARCHAR(64),
    relation_version_id VARCHAR(64),
    diagram_id VARCHAR(64),
    guide_version LONGTEXT,
    confirmed_by LONGTEXT,
    confirmed_at DATETIME(6),
    status VARCHAR(191),
    UNIQUE (round_id,version_type),
    FOREIGN KEY (round_id) REFERENCES task_round(round_id),
    FOREIGN KEY (cut_version_id) REFERENCES cut_version(version_id),
    FOREIGN KEY (element_version_id) REFERENCES element_version(version_id),
    FOREIGN KEY (relation_version_id) REFERENCES relation_version(version_id),
    FOREIGN KEY (diagram_id) REFERENCES annotation_diagram(diagram_id),
    PRIMARY KEY (final_version_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE login_session (
    token_hash BINARY(32) PRIMARY KEY,
    account_id VARCHAR(64) NOT NULL,
    system_type VARCHAR(32),
    identity_type VARCHAR(32),
    expires_at DATETIME(6) NOT NULL,
    FOREIGN KEY (account_id) REFERENCES user_account(account_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE document_range_log (
    change_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    document_id VARCHAR(64) NOT NULL,
    before_range LONGTEXT,
    after_range LONGTEXT,
    operator_id VARCHAR(64),
    changed_at DATETIME(6),
    FOREIGN KEY (document_id) REFERENCES legal_document(document_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
