-- Expand courses into a full catalogue entity and keep old qbench links working.

CREATE TABLE course_slug_redirects (
    old_slug VARCHAR(120) NOT NULL,
    course_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (old_slug),
    CONSTRAINT fk_course_redirect_course FOREIGN KEY (course_id) REFERENCES courses (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE courses
    ADD COLUMN subtitle VARCHAR(160) NULL AFTER title,
    CHANGE COLUMN summary description VARCHAR(8000) NOT NULL,
    ADD COLUMN cover_media_id BIGINT NULL AFTER description,
    ADD COLUMN level VARCHAR(20) NULL AFTER cover_media_id,
    ADD COLUMN estimated_hours DECIMAL(6,1) NULL AFTER level,
    ADD COLUMN product_tag VARCHAR(80) NULL AFTER estimated_hours,
    ADD COLUMN sort_order INT NOT NULL DEFAULT 0 AFTER status,
    ADD COLUMN free_preview_module_id BIGINT NULL AFTER sort_order,
    ADD COLUMN deleted_at DATETIME(6) NULL AFTER free_preview_module_id,
    ADD COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) AFTER deleted_at,
    ADD COLUMN updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) AFTER created_at,
    ADD COLUMN created_by BIGINT NULL AFTER updated_at,
    ADD COLUMN updated_by BIGINT NULL AFTER created_by,
    ADD COLUMN version INT NOT NULL DEFAULT 0 AFTER updated_by,
    ADD CONSTRAINT fk_courses_cover_media FOREIGN KEY (cover_media_id) REFERENCES media_assets (id),
    ADD CONSTRAINT fk_courses_preview_module FOREIGN KEY (free_preview_module_id) REFERENCES modules (id),
    ADD CONSTRAINT chk_course_level CHECK (level IS NULL OR level IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED'));

-- Keep any existing row (formerly slug qbench) as published Q Bench; otherwise insert it.
UPDATE courses
SET
    slug = 'q-bench',
    title = 'Q Bench',
    subtitle = COALESCE(subtitle, 'Resonator workstation course'),
    description = IF(
        description IS NULL OR TRIM(description) = '',
        'Design, fabricate and measure resonators on the Q Bench workstation.',
        description
    ),
    product_tag = COALESCE(product_tag, 'Q Bench'),
    status = 'PUBLISHED',
    sort_order = 0,
    updated_at = UTC_TIMESTAMP(6)
WHERE slug IN ('qbench', 'q-bench');

INSERT INTO courses (
    slug, title, subtitle, description, product_tag, status, sort_order,
    created_at, updated_at, version
)
SELECT
    'q-bench',
    'Q Bench',
    'Resonator workstation course',
    'Design, fabricate and measure resonators on the Q Bench workstation.',
    'Q Bench',
    'PUBLISHED',
    0,
    UTC_TIMESTAMP(6),
    UTC_TIMESTAMP(6),
    0
WHERE NOT EXISTS (SELECT 1 FROM courses WHERE slug = 'q-bench');

INSERT INTO course_slug_redirects (old_slug, course_id, created_at)
SELECT 'qbench', id, UTC_TIMESTAMP(6)
FROM courses
WHERE slug = 'q-bench'
ON DUPLICATE KEY UPDATE course_id = VALUES(course_id);

-- Every module must belong to a course (schema already NOT NULL; repair orphans if any).
UPDATE modules m
    CROSS JOIN (SELECT id FROM courses WHERE slug = 'q-bench' LIMIT 1) q
    LEFT JOIN courses c ON c.id = m.course_id
SET m.course_id = q.id
WHERE c.id IS NULL;
