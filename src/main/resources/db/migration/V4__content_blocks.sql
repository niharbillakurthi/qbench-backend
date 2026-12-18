-- Content blocks: keep old media/notes tables for now (deprecated), add version labels + migration log.

ALTER TABLE module_note_versions
    ADD COLUMN label VARCHAR(120) NULL AFTER version;

ALTER TABLE module_media
    COMMENT = 'DEPRECATED after V4: video/images live in module_note_versions.blocks_json; drop after confirm';

ALTER TABLE module_images
    COMMENT = 'DEPRECATED after V4: images live in content blocks; drop after confirm';

CREATE TABLE content_block_migration (
    module_id BIGINT NOT NULL,
    blocks_created INT NOT NULL,
    migrated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (module_id),
    CONSTRAINT fk_content_block_migration_module FOREIGN KEY (module_id) REFERENCES modules (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
