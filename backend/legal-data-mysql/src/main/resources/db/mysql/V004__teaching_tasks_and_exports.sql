CREATE TABLE knowledge_point (
    point_id VARCHAR(64) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description LONGTEXT,
    parent_id VARCHAR(64),
    category VARCHAR(255),
    teacher_id VARCHAR(64) NOT NULL,
    created_at DATETIME(6),
    difficulty VARCHAR(255),
    UNIQUE KEY uq_point_name (teacher_id, name),
    PRIMARY KEY (point_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE learning_material (
    material_id VARCHAR(64) NOT NULL,
    title LONGTEXT,
    content LONGTEXT,
    point_ids JSON,
    file_id VARCHAR(64),
    class_id VARCHAR(64),
    status VARCHAR(64),
    created_by LONGTEXT,
    created_at DATETIME(6),
    type VARCHAR(64),
    guide_version VARCHAR(255),
    published_at DATETIME(6),
    updated_by VARCHAR(64),
    updated_at DATETIME(6),
    KEY ix_material_class (class_id,status),
    PRIMARY KEY (material_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE learning_record (
    student_id VARCHAR(64) NOT NULL,
    material_id VARCHAR(64) NOT NULL,
    read_at DATETIME(6),
    duration_seconds INT,
    FOREIGN KEY (material_id) REFERENCES learning_material(material_id),
    PRIMARY KEY (student_id,material_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE teaching_question (
    question_id VARCHAR(64) NOT NULL,
    class_id VARCHAR(64),
    teacher_id VARCHAR(64),
    type VARCHAR(255),
    stem LONGTEXT,
    document_id VARCHAR(64),
    difficulty LONGTEXT,
    point_ids JSON,
    standard_json LONGTEXT,
    options JSON,
    answer LONGTEXT,
    guide_version VARCHAR(255),
    version INT,
    status VARCHAR(64),
    KEY ix_question_class (class_id),
    PRIMARY KEY (question_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE question_version (
    question_id VARCHAR(64) NOT NULL,
    version INT NOT NULL,
    standard_answer LONGTEXT,
    guide_version VARCHAR(255),
    effective_at DATETIME(6),
    FOREIGN KEY (question_id) REFERENCES teaching_question(question_id),
    PRIMARY KEY (question_id,version)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE exercise (
    exercise_id VARCHAR(64) NOT NULL,
    class_id VARCHAR(64),
    teacher_id VARCHAR(64),
    name VARCHAR(255),
    question_ids JSON,
    deadline DATETIME(6),
    status VARCHAR(64),
    created_at DATETIME(6),
    description LONGTEXT,
    allow_redo BOOLEAN NOT NULL DEFAULT FALSE,
    guide_version VARCHAR(255),
    published_at DATETIME(6),
    updated_by VARCHAR(64),
    updated_at DATETIME(6),
    KEY ix_exercise_class (class_id,status),
    PRIMARY KEY (exercise_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE exercise_answer (
    answer_id VARCHAR(64) NOT NULL,
    exercise_id VARCHAR(64),
    student_id VARCHAR(64) NOT NULL,
    question_id VARCHAR(64),
    answer LONGTEXT,
    submitted_at DATETIME(6),
    score DOUBLE,
    status VARCHAR(64),
    feedback LONGTEXT,
    teacher_id VARCHAR(64),
    request_id VARCHAR(128),
    differences JSON,
    feedback_at DATETIME(6),
    UNIQUE KEY uq_answer_request (student_id,request_id),
    KEY ix_answer_student (student_id,exercise_id,submitted_at),
    FOREIGN KEY (exercise_id) REFERENCES exercise(exercise_id),
    PRIMARY KEY (answer_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE teacher_feedback (
    answer_id VARCHAR(64) NOT NULL,
    teacher_id VARCHAR(64),
    content LONGTEXT,
    created_at DATETIME(6),
    FOREIGN KEY (answer_id) REFERENCES exercise_answer(answer_id),
    PRIMARY KEY (answer_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE inbox_notification (
    notification_id VARCHAR(64) NOT NULL,
    receiver_id VARCHAR(64),
    content LONGTEXT,
    type VARCHAR(255),
    sent_at DATETIME(6),
    is_read BOOLEAN,
    KEY ix_receiver_time (receiver_id,sent_at),
    PRIMARY KEY (notification_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE annotation_diagram (
    diagram_id VARCHAR(64) NOT NULL,
    relation_version_id VARCHAR(64),
    nodes JSON,
    edges JSON,
    layout LONGTEXT,
    version INT,
    review_status VARCHAR(64),
    created_by LONGTEXT,
    created_at DATETIME(6),
    KEY ix_diagram_relation (relation_version_id,version),
    FOREIGN KEY (relation_version_id) REFERENCES relation_version(version_id),
    PRIMARY KEY (diagram_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE annotation_draft (
    task_id VARCHAR(64),
    document_id VARCHAR(64),
    annotator_id VARCHAR(64) NOT NULL,
    round_id VARCHAR(64) NOT NULL,
    cut_json LONGTEXT,
    elements_json LONGTEXT,
    relations_json LONGTEXT,
    diagram_json LONGTEXT,
    saved_at DATETIME(6),
    FOREIGN KEY (round_id) REFERENCES task_round(round_id),
    PRIMARY KEY (round_id,annotator_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE export_record (
    export_id VARCHAR(64) NOT NULL,
    exporter_id VARCHAR(64) NOT NULL,
    exported_at DATETIME(6),
    task_id VARCHAR(64),
    guide_version VARCHAR(255),
    file_name LONGTEXT,
    format VARCHAR(255),
    content_type VARCHAR(255),
    data_format VARCHAR(255),
    diagram_format VARCHAR(255),
    request_id VARCHAR(128),
    file_id VARCHAR(64),
    UNIQUE KEY uq_export_request (exporter_id,request_id),
    FOREIGN KEY (file_id) REFERENCES stored_file(file_id) ON DELETE SET NULL,
    PRIMARY KEY (export_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE import_preview (
    import_id VARCHAR(64),
    task_id VARCHAR(64) NOT NULL,
    source_file_id VARCHAR(64),
    guide_version VARCHAR(255),
    preview_json LONGTEXT,
    created_at DATETIME(6),
    UNIQUE KEY uq_import_id (import_id),
    PRIMARY KEY (task_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE annotation_task (
    task_id VARCHAR(64) NOT NULL,
    source_system VARCHAR(64) NOT NULL,
    name VARCHAR(255),
    description LONGTEXT,
    deadline DATETIME(6),
    guide_version VARCHAR(255),
    document_ids JSON,
    annotator_ids JSON,
    arbiter_id VARCHAR(64),
    status VARCHAR(64),
    draft_allowed BOOLEAN,
    publisher_id VARCHAR(64),
    published_at DATETIME(6),
    withdraw_reason LONGTEXT,
    updated_by VARCHAR(64),
    updated_at DATETIME(6),
    assigned_at DATETIME(6),
    KEY ix_task_publisher (publisher_id),
    KEY ix_task_arbiter (arbiter_id),
    PRIMARY KEY (task_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE task_change_log (
    task_id VARCHAR(64),
    operator_id VARCHAR(64),
    changed_at DATETIME(6),
    action LONGTEXT,
    before_status VARCHAR(64),
    after_status VARCHAR(64),
    reason LONGTEXT,
    log_id BIGINT AUTO_INCREMENT,
    PRIMARY KEY (log_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE answer_draft (
    answer_id VARCHAR(64),
    exercise_id VARCHAR(64) NOT NULL,
    student_id VARCHAR(64) NOT NULL,
    question_id VARCHAR(64),
    answer LONGTEXT,
    submitted_at DATETIME(6),
    score DOUBLE,
    status VARCHAR(64),
    feedback LONGTEXT,
    teacher_id VARCHAR(64),
    FOREIGN KEY (exercise_id) REFERENCES exercise(exercise_id),
    PRIMARY KEY (student_id,exercise_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE weak_threshold (class_id VARCHAR(64) PRIMARY KEY, threshold_value INT NOT NULL) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
