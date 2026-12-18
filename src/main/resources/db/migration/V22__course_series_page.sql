-- Series marketing page fields on courses (publish workflow unchanged: status = DRAFT|PUBLISHED).

ALTER TABLE courses
    ADD COLUMN series_number INT NULL AFTER version,
    ADD COLUMN track VARCHAR(32) NULL AFTER series_number,
    ADD COLUMN tagline VARCHAR(240) NULL AFTER track,
    ADD COLUMN short_line VARCHAR(320) NULL AFTER tagline,
    ADD COLUMN accent_color VARCHAR(40) NULL AFTER short_line,
    ADD COLUMN series_status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE' AFTER accent_color,
    ADD COLUMN duration_weeks INT NULL AFTER series_status,
    ADD COLUMN audience VARCHAR(20) NULL AFTER duration_weeks,
    ADD COLUMN key_facts JSON NULL AFTER audience,
    ADD COLUMN workflow_steps JSON NULL AFTER key_facts,
    ADD COLUMN outcomes JSON NULL AFTER workflow_steps,
    ADD COLUMN journey_type VARCHAR(20) NULL AFTER outcomes,
    ADD COLUMN journey JSON NULL AFTER journey_type,
    ADD COLUMN tiers JSON NULL AFTER journey,
    ADD COLUMN kit_items JSON NULL AFTER tiers,
    ADD COLUMN tools JSON NULL AFTER kit_items,
    ADD COLUMN bench_type VARCHAR(20) NULL AFTER tools,
    ADD COLUMN bench_model_media_id BIGINT NULL AFTER bench_type,
    ADD COLUMN bench_tour JSON NULL AFTER bench_model_media_id,
    ADD COLUMN bench_tour_url VARCHAR(200) NULL AFTER bench_tour,
    ADD COLUMN diagram_media_id BIGINT NULL AFTER bench_tour_url,
    ADD COLUMN diagram_labels JSON NULL AFTER diagram_media_id,
    ADD COLUMN faq JSON NULL AFTER diagram_labels,
    ADD COLUMN next_course_id BIGINT NULL AFTER faq,
    ADD CONSTRAINT fk_courses_bench_model_media FOREIGN KEY (bench_model_media_id) REFERENCES media_assets (id),
    ADD CONSTRAINT fk_courses_diagram_media FOREIGN KEY (diagram_media_id) REFERENCES media_assets (id),
    ADD CONSTRAINT fk_courses_next_course FOREIGN KEY (next_course_id) REFERENCES courses (id),
    ADD CONSTRAINT chk_course_series_status CHECK (series_status IN ('AVAILABLE', 'COMING_SOON')),
    ADD CONSTRAINT chk_course_series_audience CHECK (audience IS NULL OR audience IN ('UG', 'PG', 'UG_PG')),
    ADD CONSTRAINT chk_course_journey_type CHECK (journey_type IS NULL OR journey_type IN ('WEEKS', 'MODES')),
    ADD CONSTRAINT chk_course_bench_type CHECK (bench_type IS NULL OR bench_type IN ('MODEL_3D', 'DIAGRAM', 'IMAGE'));

INSERT IGNORE INTO site_settings (setting_key, setting_value, updated_at)
VALUES
    ('home_headline', 'Build your first resonator.', UTC_TIMESTAMP(6)),
    (
        'home_subtext',
        'Three-tier hardware training kits that take you from simulation to a measured S21 curve on the bench.',
        UTC_TIMESTAMP(6)
    ),
    (
        'home_faq',
        '[{"question":"Do I need prior lab experience?","answer":"Undergraduate microwave or RF coursework is enough to start. Each series lists its audience on the course page."},{"question":"Is the hardware included?","answer":"Spark, Build and Score kits ship with the enclosure, boards and guides for the labs in QBench Devices."},{"question":"How do I get course access?","answer":"Submit an enquiry from the site. Your institution or our team confirms access after enrolment."}]',
        UTC_TIMESTAMP(6)
    ),
    (
        'home_institutions_blurb',
        'Colleges run seat-based licences: one portal for admins, roster import and progress across cohorts.',
        UTC_TIMESTAMP(6)
    ),
    (
        'home_certificate_blurb',
        'Finish the labs and quizzes to earn a certificate with a QR code employers can verify.',
        UTC_TIMESTAMP(6)
    );