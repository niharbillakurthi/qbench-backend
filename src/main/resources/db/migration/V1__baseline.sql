-- V1 baseline: schema only (no seed data).
-- Roles, the qbench course row, and default site settings are created by BootstrapData on startup.

SET FOREIGN_KEY_CHECKS = 0;

CREATE TABLE `audit_log` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `actor_id` bigint DEFAULT NULL,
  `actor_email` varchar(255) DEFAULT NULL,
  `action` varchar(64) NOT NULL,
  `entity_type` varchar(64) NOT NULL,
  `entity_id` varchar(64) DEFAULT NULL,
  `before_json` json DEFAULT NULL,
  `after_json` json DEFAULT NULL,
  `ip` varchar(64) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_audit_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `courses` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `slug` varchar(120) NOT NULL,
  `title` varchar(200) NOT NULL,
  `summary` varchar(2000) NOT NULL,
  `status` varchar(20) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_courses_slug` (`slug`),
  CONSTRAINT `chk_course_status` CHECK ((`status` in (_utf8mb4'DRAFT',_utf8mb4'PUBLISHED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `login_attempts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `email` varchar(255) DEFAULT NULL,
  `ip` varchar(64) NOT NULL,
  `success` tinyint(1) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_login_email_time` (`email`,`created_at`),
  KEY `idx_login_ip_time` (`ip`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `login_challenges` (
  `id` varchar(36) NOT NULL,
  `user_id` bigint NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `consumed_at` datetime(6) DEFAULT NULL,
  `attempts` int NOT NULL,
  PRIMARY KEY (`id`),
  KEY `fk_challenge_user` (`user_id`),
  CONSTRAINT `fk_challenge_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `media_assets` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `storage_key` varchar(200) NOT NULL,
  `original_name` varchar(200) NOT NULL,
  `content_type` varchar(80) NOT NULL,
  `size_bytes` bigint NOT NULL,
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_media_storage_key` (`storage_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `module_images` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `module_id` bigint NOT NULL,
  `asset_id` bigint DEFAULT NULL,
  `image_url` varchar(2000) DEFAULT NULL,
  `alt_text` varchar(300) NOT NULL,
  `caption` varchar(500) DEFAULT NULL,
  `sort_order` int NOT NULL,
  PRIMARY KEY (`id`),
  KEY `fk_lesson_images_asset` (`asset_id`),
  KEY `idx_module_images` (`module_id`,`sort_order`),
  CONSTRAINT `fk_images_module` FOREIGN KEY (`module_id`) REFERENCES `modules` (`id`),
  CONSTRAINT `fk_lesson_images_asset` FOREIGN KEY (`asset_id`) REFERENCES `media_assets` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `module_media` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `module_id` bigint NOT NULL,
  `media_type` varchar(20) NOT NULL,
  `source_url` varchar(2000) DEFAULT NULL,
  `provider` varchar(20) DEFAULT NULL,
  `video_id` varchar(120) DEFAULT NULL,
  `video_title` varchar(200) DEFAULT NULL,
  `duration_seconds` int DEFAULT NULL,
  `start_seconds` int DEFAULT NULL,
  `thumbnail_url` varchar(2000) DEFAULT NULL,
  `captions_url` varchar(2000) DEFAULT NULL,
  `transcript_note` varchar(2000) DEFAULT NULL,
  `mux_asset_id` varchar(120) DEFAULT NULL,
  `mux_playback_id` varchar(120) DEFAULT NULL,
  `mux_status` varchar(20) DEFAULT NULL,
  `text_status` varchar(20) NOT NULL,
  `video_status` varchar(20) NOT NULL,
  `quiz_status` varchar(20) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_module_media` (`module_id`),
  CONSTRAINT `fk_media_module` FOREIGN KEY (`module_id`) REFERENCES `modules` (`id`),
  CONSTRAINT `chk_lesson_quiz` CHECK ((`quiz_status` in (_utf8mb4'PENDING',_utf8mb4'READY'))),
  CONSTRAINT `chk_lesson_text` CHECK ((`text_status` in (_utf8mb4'DRAFT',_utf8mb4'PENDING',_utf8mb4'READY'))),
  CONSTRAINT `chk_lesson_video` CHECK ((`video_status` in (_utf8mb4'PENDING',_utf8mb4'READY'))),
  CONSTRAINT `chk_media_type` CHECK ((`media_type` in (_utf8mb4'NONE',_utf8mb4'VIDEO_URL',_utf8mb4'IMAGE',_utf8mb4'MUX')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `module_note_versions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `module_id` bigint NOT NULL,
  `version` int NOT NULL,
  `blocks_json` json NOT NULL,
  `published` tinyint(1) NOT NULL,
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_module_note_version` (`module_id`,`version`),
  CONSTRAINT `fk_notes_module` FOREIGN KEY (`module_id`) REFERENCES `modules` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `modules` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `parent_id` bigint DEFAULT NULL,
  `sort_order` int NOT NULL,
  `number_mode` varchar(20) NOT NULL DEFAULT 'AUTO',
  `custom_number` varchar(20) DEFAULT NULL,
  `title` varchar(200) NOT NULL,
  `slug` varchar(160) NOT NULL,
  `summary` varchar(2000) NOT NULL,
  `status` varchar(20) NOT NULL,
  `estimated_minutes` int DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `deleted_at` datetime(6) DEFAULT NULL,
  `parent_key` bigint GENERATED ALWAYS AS (ifnull(`parent_id`,0)) STORED,
  `cover_image_url` varchar(2000) DEFAULT NULL,
  `cover_alt` varchar(300) DEFAULT NULL,
  `row_version` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_module_slug` (`course_id`,`parent_key`,`slug`),
  KEY `idx_nodes_parent` (`parent_id`,`deleted_at`,`sort_order`),
  KEY `idx_modules_course` (`course_id`),
  CONSTRAINT `fk_nodes_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`),
  CONSTRAINT `fk_nodes_parent` FOREIGN KEY (`parent_id`) REFERENCES `modules` (`id`),
  CONSTRAINT `chk_node_status` CHECK ((`status` in (_utf8mb4'DRAFT',_utf8mb4'PUBLISHED'))),
  CONSTRAINT `chk_number_mode` CHECK ((`number_mode` in (_utf8mb4'AUTO',_utf8mb4'CUSTOM')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `recovery_codes` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `code_hash` varchar(64) NOT NULL,
  `used_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_recovery_user` (`user_id`),
  CONSTRAINT `fk_recovery_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `refresh_tokens` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `family_id` varchar(36) NOT NULL,
  `token_hash` varchar(64) NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `revoked_at` datetime(6) DEFAULT NULL,
  `replaced_by_id` bigint DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_refresh_token_hash` (`token_hash`),
  KEY `fk_refresh_replaced_by` (`replaced_by_id`),
  KEY `idx_refresh_family` (`family_id`),
  KEY `idx_refresh_user` (`user_id`),
  CONSTRAINT `fk_refresh_replaced_by` FOREIGN KEY (`replaced_by_id`) REFERENCES `refresh_tokens` (`id`),
  CONSTRAINT `fk_refresh_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `roles` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(32) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_roles_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `site_settings` (
  `setting_key` varchar(64) NOT NULL,
  `setting_value` varchar(4000) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`setting_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `totp_secrets` (
  `user_id` bigint NOT NULL,
  `iv` varbinary(12) NOT NULL,
  `ciphertext` varbinary(255) NOT NULL,
  `enabled_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`user_id`),
  CONSTRAINT `fk_totp_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `user_roles` (
  `user_id` bigint NOT NULL,
  `role_id` bigint NOT NULL,
  PRIMARY KEY (`user_id`,`role_id`),
  KEY `fk_user_roles_role` (`role_id`),
  CONSTRAINT `fk_user_roles_role` FOREIGN KEY (`role_id`) REFERENCES `roles` (`id`),
  CONSTRAINT `fk_user_roles_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `email` varchar(255) NOT NULL,
  `name` varchar(120) NOT NULL,
  `password_hash` varchar(255) NOT NULL,
  `must_change_password` tinyint(1) NOT NULL,
  `two_factor_required` tinyint(1) NOT NULL,
  `totp_enabled` tinyint(1) NOT NULL,
  `failed_login_count` int NOT NULL,
  `locked_until` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_users_email` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

SET FOREIGN_KEY_CHECKS = 1;
