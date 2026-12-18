-- Media uploads: kinds, status lifecycle, variants, library metadata.

ALTER TABLE media_assets
    ADD COLUMN kind VARCHAR(20) NOT NULL DEFAULT 'IMAGE' AFTER public_key,
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'READY' AFTER kind,
    ADD COLUMN display_name VARCHAR(200) NULL AFTER original_name,
    ADD COLUMN default_alt VARCHAR(300) NULL AFTER display_name,
    ADD COLUMN sha256 CHAR(64) NULL AFTER size_bytes,
    ADD COLUMN width INT NULL AFTER sha256,
    ADD COLUMN height INT NULL AFTER width,
    ADD COLUMN duration_seconds DECIMAL(12,3) NULL AFTER height,
    ADD COLUMN parent_id BIGINT NULL AFTER duration_seconds,
    ADD COLUMN variant VARCHAR(20) NULL AFTER parent_id,
    ADD COLUMN rejected_reason VARCHAR(500) NULL AFTER variant,
    ADD COLUMN updated_at DATETIME(6) NULL AFTER created_at,
    ADD COLUMN updated_by BIGINT NULL AFTER updated_at,
    ADD CONSTRAINT fk_media_parent FOREIGN KEY (parent_id) REFERENCES media_assets (id),
    ADD CONSTRAINT chk_media_kind CHECK (kind IN ('VIDEO', 'IMAGE', 'FILE')),
    ADD CONSTRAINT chk_media_status CHECK (status IN ('UPLOADING', 'READY', 'REJECTED')),
    ADD INDEX idx_media_status_created (status, created_at),
    ADD INDEX idx_media_kind_status (kind, status),
    ADD INDEX idx_media_parent (parent_id);

UPDATE media_assets
SET display_name = original_name,
    updated_at = created_at
WHERE display_name IS NULL;

-- Allow nested storage keys (uuid/yyyy/mm/uuid.ext).
ALTER TABLE media_assets
    MODIFY COLUMN storage_key VARCHAR(400) NOT NULL;
