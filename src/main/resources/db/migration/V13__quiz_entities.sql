-- Quizzes as first-class entities: one MODULE quiz per top-level module, one FINAL per course.

CREATE TABLE quizzes (
  id BIGINT NOT NULL AUTO_INCREMENT,
  course_id BIGINT NOT NULL,
  module_id BIGINT NULL,
  kind VARCHAR(20) NOT NULL,
  title VARCHAR(200) NOT NULL,
  status VARCHAR(20) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  created_by BIGINT NULL,
  updated_by BIGINT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT fk_quizzes_course FOREIGN KEY (course_id) REFERENCES courses (id),
  CONSTRAINT fk_quizzes_module FOREIGN KEY (module_id) REFERENCES modules (id),
  CONSTRAINT chk_quizzes_kind CHECK (kind IN ('MODULE', 'FINAL')),
  CONSTRAINT chk_quizzes_status CHECK (status IN ('DRAFT', 'PUBLISHED')),
  -- One MODULE quiz per top-level module; one FINAL quiz per course (NULL-safe via generated cols).
  final_course_key BIGINT GENERATED ALWAYS AS (CASE WHEN kind = 'FINAL' THEN course_id END) STORED,
  UNIQUE KEY uq_quizzes_module (module_id),
  UNIQUE KEY uq_quizzes_final (final_course_key),
  KEY idx_quizzes_course (course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Final quiz per course
INSERT INTO quizzes (course_id, module_id, kind, title, status, version, created_at, updated_at)
SELECT c.id, NULL, 'FINAL', 'Final quiz', 'DRAFT', 0, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
FROM courses c
WHERE c.deleted_at IS NULL;

-- Module quiz per top-level module
INSERT INTO quizzes (course_id, module_id, kind, title, status, version, created_at, updated_at)
SELECT m.course_id, m.id, 'MODULE',
       CONCAT('Module ', COALESCE(NULLIF(m.custom_number, ''), CAST(m.sort_order + 1 AS CHAR)), ' quiz'),
       'DRAFT', 0, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
FROM modules m
WHERE m.deleted_at IS NULL AND m.parent_id IS NULL;

ALTER TABLE questions
  ADD COLUMN quiz_id BIGINT NULL AFTER course_id;

-- Attach questions to the top-level module's quiz (walk up via parent_id)
UPDATE questions q
JOIN modules m ON m.id = q.module_id
LEFT JOIN modules p ON p.id = m.parent_id
LEFT JOIN modules gp ON gp.id = p.parent_id
JOIN quizzes z ON z.kind = 'MODULE'
  AND z.course_id = q.course_id
  AND z.module_id = COALESCE(gp.id, p.id, m.id)
SET q.quiz_id = z.id
WHERE q.quiz_id IS NULL;

-- Orphans (no module path) go to final quiz
UPDATE questions q
JOIN quizzes z ON z.kind = 'FINAL' AND z.course_id = q.course_id
SET q.quiz_id = z.id
WHERE q.quiz_id IS NULL;

ALTER TABLE questions
  MODIFY quiz_id BIGINT NOT NULL,
  ADD CONSTRAINT fk_questions_quiz FOREIGN KEY (quiz_id) REFERENCES quizzes (id),
  ADD KEY idx_questions_quiz_status (quiz_id, status, deleted_at);

ALTER TABLE questions DROP FOREIGN KEY fk_questions_module;
ALTER TABLE questions DROP KEY idx_questions_module_status;
ALTER TABLE questions DROP COLUMN module_id;

-- Settings: MODULE -> QUIZ, add final-quiz fields
ALTER TABLE quiz_settings
  ADD COLUMN source VARCHAR(30) NULL AFTER require_module_completion,
  ADD COLUMN require_all_module_quizzes_passed TINYINT(1) NOT NULL DEFAULT 1 AFTER source;

UPDATE quiz_settings qs
JOIN quizzes z ON z.kind = 'MODULE' AND z.module_id = qs.scope_id
SET qs.scope = 'QUIZ', qs.scope_id = z.id
WHERE qs.scope = 'MODULE';

-- Drop old check and add new (MySQL 8: drop by recreating)
ALTER TABLE quiz_settings DROP CHECK chk_quiz_settings_scope;
ALTER TABLE quiz_settings
  ADD CONSTRAINT chk_quiz_settings_scope CHECK (scope IN ('GLOBAL', 'COURSE', 'QUIZ')),
  ADD CONSTRAINT chk_quiz_settings_source CHECK (
    source IS NULL OR source IN ('OWN_QUESTIONS', 'ALL_MODULE_QUESTIONS', 'BOTH')
  );

-- Attempts: add quiz_id
ALTER TABLE quiz_attempts
  ADD COLUMN quiz_id BIGINT NULL AFTER user_id;

UPDATE quiz_attempts a
JOIN quizzes z ON z.kind = 'MODULE' AND z.module_id = a.module_id
SET a.quiz_id = z.id
WHERE a.quiz_id IS NULL;

ALTER TABLE quiz_attempts
  MODIFY quiz_id BIGINT NOT NULL,
  ADD CONSTRAINT fk_qattempt_quiz FOREIGN KEY (quiz_id) REFERENCES quizzes (id),
  ADD KEY idx_qattempt_user_quiz (user_id, quiz_id, status);

ALTER TABLE quiz_attempts DROP FOREIGN KEY fk_qattempt_module;
ALTER TABLE quiz_attempts DROP KEY idx_qattempt_user_module;
ALTER TABLE quiz_attempts DROP KEY idx_qattempt_module;
ALTER TABLE quiz_attempts DROP COLUMN module_id;
