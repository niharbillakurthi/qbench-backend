-- Course intro video (public on published courses).

ALTER TABLE courses
    ADD COLUMN intro_video_type VARCHAR(20) NOT NULL DEFAULT 'NONE' AFTER free_preview_module_id,
    ADD COLUMN intro_video_url VARCHAR(2000) NULL AFTER intro_video_type,
    ADD COLUMN intro_video_media_id BIGINT NULL AFTER intro_video_url,
    ADD COLUMN intro_video_poster_media_id BIGINT NULL AFTER intro_video_media_id,
    ADD COLUMN intro_video_title VARCHAR(120) NULL AFTER intro_video_poster_media_id,
    ADD COLUMN intro_video_duration_seconds INT NULL AFTER intro_video_title,
    ADD CONSTRAINT chk_course_intro_video_type
        CHECK (intro_video_type IN ('NONE', 'LINK', 'UPLOAD')),
    ADD CONSTRAINT fk_course_intro_video_media
        FOREIGN KEY (intro_video_media_id) REFERENCES media_assets (id),
    ADD CONSTRAINT fk_course_intro_poster_media
        FOREIGN KEY (intro_video_poster_media_id) REFERENCES media_assets (id);
