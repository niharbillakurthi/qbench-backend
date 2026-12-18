-- STEP 1C-2: lesson/course progress, module unlocks, course learning rules

ALTER TABLE courses
  ADD COLUMN video_complete_percent INT NOT NULL DEFAULT 90,
  ADD COLUMN reading_min_ratio DECIMAL(4, 2) NOT NULL DEFAULT 0.50,
  ADD COLUMN reading_wpm INT NOT NULL DEFAULT 200,
  ADD COLUMN require_lessons_for_quiz TINYINT(1) NOT NULL DEFAULT 1,
  ADD COLUMN sequential_modules TINYINT(1) NOT NULL DEFAULT 1,
  ADD COLUMN require_all_quizzes_for_final TINYINT(1) NOT NULL DEFAULT 1;

CREATE TABLE lesson_progress (
  user_id BIGINT NOT NULL,
  module_id BIGINT NOT NULL,
  video_duration_seconds INT NULL,
  watched_ranges JSON NULL,
  video_percent DECIMAL(5, 2) NOT NULL DEFAULT 0,
  reading_active_seconds INT NOT NULL DEFAULT 0,
  expected_reading_seconds INT NOT NULL DEFAULT 0,
  scrolled_to_end TINYINT(1) NOT NULL DEFAULT 0,
  first_opened_at DATETIME(6) NOT NULL,
  last_seen_at DATETIME(6) NOT NULL,
  completed_at DATETIME(6) NULL,
  completion_source VARCHAR(20) NULL,
  PRIMARY KEY (user_id, module_id),
  KEY idx_lesson_progress_module (module_id),
  KEY idx_lesson_progress_user (user_id),
  CONSTRAINT fk_lesson_progress_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_lesson_progress_module FOREIGN KEY (module_id) REFERENCES modules (id)
);

CREATE TABLE course_progress (
  user_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  lessons_completed INT NOT NULL DEFAULT 0,
  lessons_total INT NOT NULL DEFAULT 0,
  quizzes_passed INT NOT NULL DEFAULT 0,
  quizzes_total INT NOT NULL DEFAULT 0,
  final_passed TINYINT(1) NOT NULL DEFAULT 0,
  percent DECIMAL(5, 2) NOT NULL DEFAULT 0,
  active_seconds_total INT NOT NULL DEFAULT 0,
  last_module_id BIGINT NULL,
  last_activity_at DATETIME(6) NULL,
  completed_at DATETIME(6) NULL,
  PRIMARY KEY (user_id, course_id),
  KEY idx_course_progress_course (course_id),
  KEY idx_course_progress_user (user_id),
  CONSTRAINT fk_course_progress_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_course_progress_course FOREIGN KEY (course_id) REFERENCES courses (id)
);

CREATE TABLE module_unlocks (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  module_id BIGINT NOT NULL,
  unlocked_by BIGINT NOT NULL,
  reason VARCHAR(500) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  UNIQUE KEY uq_module_unlock_user_module (user_id, module_id),
  KEY idx_module_unlocks_module (module_id),
  CONSTRAINT fk_module_unlocks_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_module_unlocks_module FOREIGN KEY (module_id) REFERENCES modules (id)
);
