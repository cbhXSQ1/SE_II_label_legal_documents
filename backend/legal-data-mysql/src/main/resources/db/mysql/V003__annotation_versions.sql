CREATE TABLE cut_version (
    revision BIGINT AUTO_INCREMENT PRIMARY KEY,
    version_id VARCHAR(64) NOT NULL UNIQUE,
    round_id VARCHAR(64) NOT NULL,
    annotator_id VARCHAR(64),
    cut_points JSON,
    paragraph_ids JSON,
    saved_at DATETIME(6) NOT NULL,
    KEY ix_cut_round_actor (round_id, annotator_id, saved_at, revision),
    FOREIGN KEY (round_id) REFERENCES task_round(round_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE element_version (
    revision BIGINT AUTO_INCREMENT PRIMARY KEY,
    version_id VARCHAR(64) NOT NULL UNIQUE,
    cut_version_id VARCHAR(64) NOT NULL,
    elements JSON NOT NULL,
    KEY ix_element_parent (cut_version_id, revision),
    FOREIGN KEY (cut_version_id) REFERENCES cut_version(version_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE relation_version (
    revision BIGINT AUTO_INCREMENT PRIMARY KEY,
    version_id VARCHAR(64) NOT NULL UNIQUE,
    element_version_id VARCHAR(64) NOT NULL,
    relations JSON NOT NULL,
    KEY ix_relation_parent (element_version_id, revision),
    FOREIGN KEY (element_version_id) REFERENCES element_version(version_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
