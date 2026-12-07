CREATE TABLE exercise_answer_item (
    item_id VARCHAR(64) NOT NULL,
    answer_id VARCHAR(64) NOT NULL,
    question_id VARCHAR(64) NOT NULL,
    answer LONGTEXT,
    score DOUBLE,
    differences JSON,
    UNIQUE KEY uq_answer_item (answer_id,question_id),
    KEY ix_item_question (question_id),
    FOREIGN KEY (answer_id) REFERENCES exercise_answer(answer_id) ON DELETE CASCADE,
    PRIMARY KEY (item_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE answer_timing (
    answer_id VARCHAR(64) NOT NULL,
    started_at DATETIME(6),
    completed_at DATETIME(6),
    duration_seconds BIGINT,
    FOREIGN KEY (answer_id) REFERENCES exercise_answer(answer_id) ON DELETE CASCADE,
    PRIMARY KEY (answer_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
