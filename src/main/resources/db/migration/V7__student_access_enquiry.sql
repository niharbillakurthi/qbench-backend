-- Student access grants, auth tokens (invite/reset), enquiries, user account flags.

SET @db := DATABASE();

SET @sql := (
  SELECT IF(
    EXISTS(
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'users' AND COLUMN_NAME = 'disabled_at'),
    'SELECT 1',
    'ALTER TABLE users ADD COLUMN disabled_at DATETIME(6) NULL AFTER locked_until, ADD COLUMN last_login_at DATETIME(6) NULL AFTER disabled_at, ADD COLUMN activated_at DATETIME(6) NULL AFTER last_login_at'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := (
  SELECT IF(
    EXISTS(
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'refresh_tokens' AND COLUMN_NAME = 'last_used_at'),
    'SELECT 1',
    'ALTER TABLE refresh_tokens ADD COLUMN last_used_at DATETIME(6) NULL AFTER created_at, ADD COLUMN absolute_expires_at DATETIME(6) NULL AFTER last_used_at'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

UPDATE refresh_tokens
SET last_used_at = COALESCE(last_used_at, created_at),
    absolute_expires_at = COALESCE(absolute_expires_at, DATE_ADD(created_at, INTERVAL 12 HOUR))
WHERE absolute_expires_at IS NULL OR last_used_at IS NULL;

CREATE TABLE IF NOT EXISTS auth_tokens (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    purpose VARCHAR(20) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    used_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_auth_token_hash (token_hash),
    KEY idx_auth_token_user (user_id),
    KEY idx_auth_token_purpose_exp (purpose, expires_at),
    CONSTRAINT fk_auth_token_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT chk_auth_token_purpose CHECK (purpose IN ('INVITE', 'RESET'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS course_access (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    source VARCHAR(20) NOT NULL,
    starts_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    granted_by BIGINT NULL,
    note VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    active_course_id BIGINT
        GENERATED ALWAYS AS (IF(revoked_at IS NULL, course_id, NULL)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uq_access_active_user_course (user_id, active_course_id),
    KEY idx_access_user (user_id),
    KEY idx_access_course (course_id),
    KEY idx_access_active (user_id, course_id, revoked_at, expires_at),
    CONSTRAINT fk_access_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_access_course FOREIGN KEY (course_id) REFERENCES courses (id),
    CONSTRAINT fk_access_granted_by FOREIGN KEY (granted_by) REFERENCES users (id),
    CONSTRAINT chk_access_source CHECK (source IN ('MANUAL', 'ENQUIRY', 'COLLEGE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS enquiries (
    id BIGINT NOT NULL AUTO_INCREMENT,
    type VARCHAR(20) NOT NULL,
    full_name VARCHAR(120) NOT NULL,
    email VARCHAR(255) NOT NULL,
    phone VARCHAR(40) NULL,
    organisation VARCHAR(200) NULL,
    role_label VARCHAR(40) NOT NULL,
    course_id BIGINT NULL,
    learners INT NULL,
    message VARCHAR(1000) NULL,
    consent_version VARCHAR(40) NOT NULL,
    consent_at DATETIME(6) NOT NULL,
    status VARCHAR(30) NOT NULL,
    assigned_to BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_enquiry_status (status),
    KEY idx_enquiry_type (type),
    KEY idx_enquiry_course (course_id),
    KEY idx_enquiry_created (created_at),
    KEY idx_enquiry_email (email),
    CONSTRAINT fk_enquiry_course FOREIGN KEY (course_id) REFERENCES courses (id),
    CONSTRAINT fk_enquiry_assignee FOREIGN KEY (assigned_to) REFERENCES users (id),
    CONSTRAINT chk_enquiry_type CHECK (type IN ('INDIVIDUAL', 'COLLEGE')),
    CONSTRAINT chk_enquiry_status CHECK (status IN (
        'NEW', 'CONTACTED', 'IN_DISCUSSION', 'ACCESS_GRANTED', 'NOT_PROCEEDING'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS enquiry_notes (
    id BIGINT NOT NULL AUTO_INCREMENT,
    enquiry_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    body VARCHAR(2000) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_enquiry_note_enquiry (enquiry_id),
    CONSTRAINT fk_enquiry_note_enquiry FOREIGN KEY (enquiry_id) REFERENCES enquiries (id),
    CONSTRAINT fk_enquiry_note_author FOREIGN KEY (author_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'defaultAccessDays', '365', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM site_settings WHERE setting_key = 'defaultAccessDays');

INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'salesEmail', 'sales@qbitforce.example', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM site_settings WHERE setting_key = 'salesEmail');

INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'enquiryAutoReply', 'Thanks, our team will contact you within 2 working days.', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM site_settings WHERE setting_key = 'enquiryAutoReply');

INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'adminMayGrantAccess', 'true', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM site_settings WHERE setting_key = 'adminMayGrantAccess');

INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'consentVersion', '2026-03-01', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM site_settings WHERE setting_key = 'consentVersion');
