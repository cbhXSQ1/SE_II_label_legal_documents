CREATE TABLE stored_file (
    file_id VARCHAR(64) PRIMARY KEY,
    file_name TEXT NOT NULL,
    file_format VARCHAR(128),
    content LONGBLOB NOT NULL,
    uploader_id VARCHAR(64) NOT NULL,
    uploaded_at DATETIME(6) NOT NULL,
    file_type VARCHAR(64) NOT NULL
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE guide_version (
    version VARCHAR(128) PRIMARY KEY,
    scope TEXT NOT NULL,
    imported_at DATETIME(6) NOT NULL,
    operator_id VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    tags JSON,
    non_proposition_types JSON,
    proposition_types JSON,
    relation_types JSON,
    diagram_rules LONGTEXT,
    file_id VARCHAR(64),
    KEY ix_guide_status_import (status, imported_at),
    FOREIGN KEY (file_id) REFERENCES stored_file(file_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE guide_reference (
    object_type VARCHAR(64) NOT NULL,
    object_id VARCHAR(64) NOT NULL,
    version VARCHAR(128) NOT NULL,
    PRIMARY KEY (object_type, object_id),
    FOREIGN KEY (version) REFERENCES guide_version(version)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE guide_reading (
    user_id VARCHAR(64) NOT NULL,
    version VARCHAR(128) NOT NULL,
    read_at DATETIME(6) NOT NULL,
    confirmed_at DATETIME(6),
    confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (user_id, version),
    FOREIGN KEY (version) REFERENCES guide_version(version)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
