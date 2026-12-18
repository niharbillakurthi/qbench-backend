-- Module quizzes: question bank, settings inheritance, attempts, module completion.

CREATE TABLE questions (
  id BIGINT NOT NULL AUTO_INCREMENT,
  course_id BIGINT NOT NULL,
  module_id BIGINT NOT NULL,
  type VARCHAR(20) NOT NULL,
  text VARCHAR(2000) NOT NULL,
  image_media_id BIGINT NULL,
  explanation VARCHAR(2000) NULL,
  difficulty VARCHAR(10) NOT NULL,
  tags JSON NULL,
  status VARCHAR(20) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  created_by BIGINT NULL,
  updated_by BIGINT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  deleted_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  CONSTRAINT fk_questions_course FOREIGN KEY (course_id) REFERENCES courses (id),
  CONSTRAINT fk_questions_module FOREIGN KEY (module_id) REFERENCES modules (id),
  CONSTRAINT fk_questions_image FOREIGN KEY (image_media_id) REFERENCES media_assets (id),
  CONSTRAINT chk_questions_type CHECK (type IN ('SINGLE', 'MULTIPLE', 'TRUE_FALSE')),
  CONSTRAINT chk_questions_difficulty CHECK (difficulty IN ('EASY', 'MEDIUM', 'HARD')),
  CONSTRAINT chk_questions_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
  KEY idx_questions_module_status (module_id, status, deleted_at),
  KEY idx_questions_course (course_id, deleted_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE question_options (
  id BIGINT NOT NULL AUTO_INCREMENT,
  question_id BIGINT NOT NULL,
  label VARCHAR(500) NOT NULL,
  is_correct TINYINT(1) NOT NULL,
  sort_order INT NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT fk_qopts_question FOREIGN KEY (question_id) REFERENCES questions (id) ON DELETE CASCADE,
  KEY idx_qopts_question (question_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE quiz_settings (
  id BIGINT NOT NULL AUTO_INCREMENT,
  scope VARCHAR(20) NOT NULL,
  scope_id BIGINT NULL,
  question_count INT NOT NULL DEFAULT 5,
  easy_count INT NOT NULL DEFAULT 2,
  medium_count INT NOT NULL DEFAULT 2,
  hard_count INT NOT NULL DEFAULT 1,
  pass_percent INT NOT NULL DEFAULT 60,
  time_limit_minutes INT NULL,
  max_attempts INT NULL,
  cooldown_minutes INT NOT NULL DEFAULT 10,
  shuffle_options TINYINT(1) NOT NULL DEFAULT 1,
  show_answers_after_submit VARCHAR(20) NOT NULL DEFAULT 'ALWAYS',
  require_module_completion TINYINT(1) NOT NULL DEFAULT 0,
  updated_by BIGINT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT chk_quiz_settings_scope CHECK (scope IN ('GLOBAL', 'COURSE', 'MODULE')),
  CONSTRAINT chk_quiz_settings_show CHECK (show_answers_after_submit IN ('ALWAYS', 'AFTER_PASS', 'NEVER')),
  UNIQUE KEY uq_quiz_settings_scope (scope, scope_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO quiz_settings (
  scope, scope_id, question_count, easy_count, medium_count, hard_count, pass_percent,
  time_limit_minutes, max_attempts, cooldown_minutes, shuffle_options, show_answers_after_submit,
  require_module_completion, updated_at
) VALUES (
  'GLOBAL', NULL, 5, 2, 2, 1, 60, NULL, NULL, 10, 1, 'ALWAYS', 0, UTC_TIMESTAMP(6)
);

CREATE TABLE quiz_attempts (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  module_id BIGINT NOT NULL,
  status VARCHAR(20) NOT NULL,
  started_at DATETIME(6) NOT NULL,
  submitted_at DATETIME(6) NULL,
  expires_at DATETIME(6) NULL,
  score INT NULL,
  total INT NULL,
  percent DECIMAL(5,2) NULL,
  passed TINYINT(1) NULL,
  PRIMARY KEY (id),
  CONSTRAINT fk_qattempt_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_qattempt_module FOREIGN KEY (module_id) REFERENCES modules (id),
  CONSTRAINT chk_qattempt_status CHECK (status IN ('IN_PROGRESS', 'SUBMITTED', 'EXPIRED')),
  KEY idx_qattempt_user_module (user_id, module_id, status),
  KEY idx_qattempt_module (module_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE quiz_attempt_questions (
  attempt_id BIGINT NOT NULL,
  question_id BIGINT NOT NULL,
  position INT NOT NULL,
  option_order JSON NOT NULL,
  selected_option_ids JSON NULL,
  is_correct TINYINT(1) NULL,
  PRIMARY KEY (attempt_id, question_id),
  CONSTRAINT fk_qaq_attempt FOREIGN KEY (attempt_id) REFERENCES quiz_attempts (id) ON DELETE CASCADE,
  CONSTRAINT fk_qaq_question FOREIGN KEY (question_id) REFERENCES questions (id),
  KEY idx_qaq_question (question_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE module_completions (
  user_id BIGINT NOT NULL,
  module_id BIGINT NOT NULL,
  completed_at DATETIME(6) NOT NULL,
  PRIMARY KEY (user_id, module_id),
  CONSTRAINT fk_mcomp_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_mcomp_module FOREIGN KEY (module_id) REFERENCES modules (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
