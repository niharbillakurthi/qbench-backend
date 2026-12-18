-- Public media URLs use an unguessable key, not the numeric id.

ALTER TABLE media_assets
    ADD COLUMN public_key VARCHAR(36) NULL AFTER id;

UPDATE media_assets
SET public_key = UUID()
WHERE public_key IS NULL;

ALTER TABLE media_assets
    MODIFY public_key VARCHAR(36) NOT NULL,
    ADD UNIQUE KEY uq_media_public_key (public_key);

-- Rewrite stored references that used /api/media/{numericId}.
UPDATE module_images mi
    INNER JOIN media_assets ma ON mi.asset_id = ma.id
SET mi.image_url = CONCAT('/api/media/', ma.public_key);

UPDATE module_images mi
    INNER JOIN media_assets ma ON mi.image_url = CONCAT('/api/media/', ma.id)
SET mi.image_url = CONCAT('/api/media/', ma.public_key);

UPDATE modules m
    INNER JOIN media_assets ma ON m.cover_image_url = CONCAT('/api/media/', ma.id)
SET m.cover_image_url = CONCAT('/api/media/', ma.public_key);

UPDATE module_media mm
    INNER JOIN media_assets ma ON mm.thumbnail_url = CONCAT('/api/media/', ma.id)
SET mm.thumbnail_url = CONCAT('/api/media/', ma.public_key);

UPDATE module_media mm
    INNER JOIN media_assets ma ON mm.captions_url = CONCAT('/api/media/', ma.id)
SET mm.captions_url = CONCAT('/api/media/', ma.public_key);

-- Longer ids first so /api/media/12 is not partially rewritten by id 1.
UPDATE module_note_versions nv
    INNER JOIN media_assets ma
        ON CAST(nv.blocks_json AS CHAR CHARACTER SET utf8mb4)
            LIKE CONCAT('%/api/media/', ma.id, '%')
SET nv.blocks_json = CAST(
    REGEXP_REPLACE(
        CAST(nv.blocks_json AS CHAR CHARACTER SET utf8mb4),
        CONCAT('/api/media/', ma.id, '([^0-9]|$)'),
        CONCAT('/api/media/', ma.public_key, '$1')
    ) AS JSON
);
