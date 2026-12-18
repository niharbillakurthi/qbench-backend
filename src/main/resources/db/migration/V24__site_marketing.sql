-- Company-site product fields on courses + marketing pages + resources.

ALTER TABLE courses
    ADD COLUMN hero_media_id BIGINT NULL AFTER next_course_id,
    ADD COLUMN hero_video_media_id BIGINT NULL AFTER hero_media_id,
    ADD COLUMN gallery JSON NULL AFTER hero_video_media_id,
    ADD COLUMN included_items JSON NULL AFTER gallery,
    ADD COLUMN experiments JSON NULL AFTER included_items,
    ADD COLUMN product_specs JSON NULL AFTER experiments,
    ADD COLUMN product_downloads JSON NULL AFTER product_specs,
    ADD COLUMN related_lab_ids JSON NULL AFTER product_downloads,
    ADD COLUMN overview_text TEXT NULL AFTER related_lab_ids,
    ADD COLUMN overview_media_id BIGINT NULL AFTER overview_text,
    ADD CONSTRAINT fk_courses_hero_media FOREIGN KEY (hero_media_id) REFERENCES media_assets (id),
    ADD CONSTRAINT fk_courses_hero_video_media FOREIGN KEY (hero_video_media_id) REFERENCES media_assets (id),
    ADD CONSTRAINT fk_courses_overview_media FOREIGN KEY (overview_media_id) REFERENCES media_assets (id);

CREATE TABLE site_marketing_pages (
    slug VARCHAR(40) NOT NULL,
    content JSON NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    updated_by BIGINT NULL,
    PRIMARY KEY (slug)
);

INSERT INTO site_marketing_pages (slug, content, updated_at) VALUES
    ('home', '{}', UTC_TIMESTAMP(6)),
    ('institutions', '{}', UTC_TIMESTAMP(6)),
    ('students', '{}', UTC_TIMESTAMP(6)),
    ('about', '{}', UTC_TIMESTAMP(6));

CREATE TABLE site_resources (
    id BIGINT NOT NULL AUTO_INCREMENT,
    title VARCHAR(200) NOT NULL,
    resource_type VARCHAR(20) NOT NULL,
    media_id BIGINT NULL,
    external_url VARCHAR(500) NULL,
    thumbnail_media_id BIGINT NULL,
    summary VARCHAR(500) NULL,
    published TINYINT(1) NOT NULL DEFAULT 0,
    sort_order INT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_site_resources_published (published, sort_order),
    CONSTRAINT fk_site_resources_media FOREIGN KEY (media_id) REFERENCES media_assets (id),
    CONSTRAINT fk_site_resources_thumb FOREIGN KEY (thumbnail_media_id) REFERENCES media_assets (id),
    CONSTRAINT chk_site_resource_type CHECK (resource_type IN ('BROCHURE', 'LAB_GUIDE', 'ARTICLE', 'VIDEO'))
);
