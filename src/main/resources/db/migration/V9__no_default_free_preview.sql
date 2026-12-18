-- Free preview is opt-in. Only the course intro video is public by default.
UPDATE courses SET free_preview_module_id = NULL WHERE slug = 'q-bench';
