CREATE TABLE unit (
    unit_id VARCHAR(64) NOT NULL,
    name VARCHAR(191) NOT NULL,
    name_norm VARCHAR(191) NOT NULL,
    code VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    admin_account_id VARCHAR(64),
    created_from_application_id VARCHAR(64),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    UNIQUE KEY uk_unit_name_norm (name_norm),
    UNIQUE KEY uk_unit_code (code),
    PRIMARY KEY (unit_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

ALTER TABLE user_account
    ADD COLUMN unit_id VARCHAR(64) NULL,
    ADD COLUMN org_role VARCHAR(32) NOT NULL DEFAULT 'MEMBER',
    ADD KEY ix_account_unit (unit_id),
    ADD CONSTRAINT fk_account_unit FOREIGN KEY (unit_id) REFERENCES unit(unit_id);

ALTER TABLE account_application
    ADD COLUMN unit_mode VARCHAR(16) NULL,
    ADD COLUMN unit_id VARCHAR(64) NULL,
    ADD COLUMN requested_unit_name VARCHAR(191) NULL,
    ADD COLUMN requested_unit_name_norm VARCHAR(191) NULL,
    ADD COLUMN student_no VARCHAR(64) NULL,
    ADD COLUMN teacher_no VARCHAR(64) NULL,
    ADD COLUMN created_unit_id VARCHAR(64) NULL,
    ADD COLUMN created_account_id VARCHAR(64) NULL,
    ADD COLUMN delivery_secret LONGTEXT NULL,
    ADD COLUMN reviewed_at DATETIME(6) NULL,
    ADD KEY ix_application_unit (unit_mode, unit_id, status),
    ADD KEY ix_application_new_unit (requested_unit_name_norm, status);

CREATE TABLE account_login_sequence (
    seq BIGINT NOT NULL AUTO_INCREMENT,
    created_at DATETIME(6),
    PRIMARY KEY (seq)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

-- 旧账号统一归入默认单位，保留既有演示与任务流转；管理员仍作为平台总管理员。
INSERT INTO unit (unit_id, name, name_norm, code, status, created_at, updated_at)
SELECT 'unit_default', '默认单位', '默认单位', 'UNIT_DEFAULT', 'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (SELECT 1 FROM unit WHERE name_norm = '默认单位');

UPDATE user_account
SET unit_id = 'unit_default', unit = '默认单位', org_role = 'MEMBER'
WHERE unit_id IS NULL AND NOT JSON_CONTAINS(roles, JSON_OBJECT('code', 'ADMIN'));

UPDATE user_account
SET unit_id = NULL, org_role = 'MEMBER'
WHERE JSON_CONTAINS(roles, JSON_OBJECT('code', 'ADMIN'));

-- 若已有管理员账号，复制其密码摘要创建默认单位管理员，便于旧库直接演示单位审批。
INSERT IGNORE INTO user_account
    (account_id, login_name, password_hash, name, unit, unit_id, status, roles, org_role)
SELECT 'unit_admin_default', 'unitadmin', password_hash, '默认单位管理员', '默认单位', 'unit_default',
       'ENABLED', JSON_ARRAY(JSON_OBJECT('code', 'UNIT_ADMIN', 'name', '单位管理员', 'system', 'ADMIN')),
       'UNIT_ADMIN'
FROM user_account
WHERE login_name = 'admin'
LIMIT 1;

UPDATE unit
SET admin_account_id = (SELECT a.account_id FROM user_account a WHERE a.login_name = 'unitadmin' LIMIT 1)
WHERE unit_id = 'unit_default'
  AND EXISTS (SELECT 1 FROM user_account a WHERE a.login_name = 'unitadmin');
