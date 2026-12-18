-- Soft-delete for users + normalize emails. Duplicate emails after normalize are reported
-- (not merged) by renaming non-primary rows so UNIQUE(email) still holds.

ALTER TABLE users
  ADD COLUMN deleted_at DATETIME(6) NULL AFTER disabled_at;

CREATE TABLE IF NOT EXISTS _v20_email_normalize_dupes (
    kept_user_id BIGINT NOT NULL,
    renamed_user_id BIGINT NOT NULL,
    original_email VARCHAR(255) NOT NULL,
    normalized_email VARCHAR(255) NOT NULL,
    reported_at DATETIME(6) NOT NULL,
    PRIMARY KEY (renamed_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Report and rename secondary duplicates under LOWER(TRIM(email)).
INSERT INTO _v20_email_normalize_dupes (kept_user_id, renamed_user_id, original_email, normalized_email, reported_at)
SELECT
    kept.id,
    dupe.id,
    dupe.email,
    LOWER(TRIM(dupe.email)),
    UTC_TIMESTAMP(6)
FROM users dupe
JOIN users kept
  ON LOWER(TRIM(kept.email)) = LOWER(TRIM(dupe.email))
 AND kept.id < dupe.id
 AND NOT EXISTS (
      SELECT 1 FROM users earlier
      WHERE LOWER(TRIM(earlier.email)) = LOWER(TRIM(dupe.email))
        AND earlier.id < kept.id
  );

UPDATE users u
JOIN _v20_email_normalize_dupes d ON d.renamed_user_id = u.id
SET u.email = CONCAT('dup-', u.id, '@invalid.local');

UPDATE users
SET email = LOWER(TRIM(email))
WHERE email <> LOWER(TRIM(email));

CREATE TABLE IF NOT EXISTS course_progress_archive (
    id BIGINT NOT NULL AUTO_INCREMENT,
    archived_at DATETIME(6) NOT NULL,
    user_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    lessons_completed INT NOT NULL DEFAULT 0,
    lessons_total INT NOT NULL DEFAULT 0,
    quizzes_passed INT NOT NULL DEFAULT 0,
    quizzes_total INT NOT NULL DEFAULT 0,
    final_passed TINYINT(1) NOT NULL DEFAULT 0,
    percent DECIMAL(5,2) NOT NULL DEFAULT 0,
    active_seconds_total INT NOT NULL DEFAULT 0,
    last_module_id BIGINT NULL,
    last_activity_at DATETIME(6) NULL,
    completed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    KEY idx_cpa_user (user_id),
    KEY idx_cpa_course (course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS lesson_progress_archive (
    id BIGINT NOT NULL AUTO_INCREMENT,
    archived_at DATETIME(6) NOT NULL,
    user_id BIGINT NOT NULL,
    module_id BIGINT NOT NULL,
    video_duration_seconds INT NULL,
    watched_ranges JSON NULL,
    video_percent DECIMAL(5,2) NOT NULL DEFAULT 0,
    reading_active_seconds INT NOT NULL DEFAULT 0,
    expected_reading_seconds INT NOT NULL DEFAULT 0,
    scrolled_to_end TINYINT(1) NOT NULL DEFAULT 0,
    first_opened_at DATETIME(6) NULL,
    last_seen_at DATETIME(6) NULL,
    completed_at DATETIME(6) NULL,
    completion_source VARCHAR(20) NULL,
    PRIMARY KEY (id),
    KEY idx_lpa_user (user_id),
    KEY idx_lpa_module (module_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
