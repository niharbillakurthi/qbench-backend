-- Mux provider columns on media_assets. Existing rows stay LOCAL/S3.
ALTER TABLE media_assets
    ADD COLUMN provider VARCHAR(10) NOT NULL DEFAULT 'LOCAL' AFTER kind,
    ADD COLUMN mux_upload_id VARCHAR(80) NULL AFTER rejected_reason,
    ADD COLUMN mux_asset_id VARCHAR(80) NULL AFTER mux_upload_id,
    ADD COLUMN mux_playback_id VARCHAR(80) NULL AFTER mux_asset_id,
    ADD COLUMN mux_status VARCHAR(20) NULL AFTER mux_playback_id,
    ADD COLUMN aspect_ratio VARCHAR(32) NULL AFTER duration_seconds,
    ADD COLUMN max_resolution VARCHAR(20) NULL AFTER aspect_ratio,
    ADD COLUMN error_message VARCHAR(500) NULL AFTER max_resolution;

UPDATE media_assets
SET provider = CASE
                   WHEN storage_key LIKE 's3/%' OR storage_key LIKE 's3:%' THEN 'S3'
                   ELSE 'LOCAL'
    END
WHERE provider = 'LOCAL';

CREATE INDEX idx_media_provider ON media_assets (provider);
CREATE INDEX idx_media_mux_upload ON media_assets (mux_upload_id);
CREATE INDEX idx_media_mux_asset ON media_assets (mux_asset_id);
CREATE INDEX idx_media_mux_status ON media_assets (provider, mux_status);

CREATE TABLE mux_webhook_events
(
    event_id    VARCHAR(80)  NOT NULL,
    received_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (event_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
