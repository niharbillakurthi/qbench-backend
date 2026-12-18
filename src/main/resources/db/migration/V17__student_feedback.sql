-- Student feedback on lessons and module ratings, plus report thresholds

CREATE TABLE lesson_feedback (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  module_id BIGINT NOT NULL,
  understood TINYINT(1) NOT NULL,
  reasons JSON NOT NULL,
  comment VARCHAR(500) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  UNIQUE KEY uq_lesson_feedback_user_module (user_id, module_id),
  KEY idx_lesson_feedback_course_module (course_id, module_id),
  KEY idx_lesson_feedback_course_created (course_id, created_at),
  CONSTRAINT fk_lesson_feedback_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_lesson_feedback_course FOREIGN KEY (course_id) REFERENCES courses (id),
  CONSTRAINT fk_lesson_feedback_module FOREIGN KEY (module_id) REFERENCES modules (id)
);

CREATE TABLE module_rating (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  top_module_id BIGINT NOT NULL,
  stars INT NOT NULL,
  comment VARCHAR(500) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  UNIQUE KEY uq_module_rating_user_module (user_id, top_module_id),
  KEY idx_module_rating_course_module (course_id, top_module_id),
  KEY idx_module_rating_course_created (course_id, created_at),
  CONSTRAINT chk_module_rating_stars CHECK (stars BETWEEN 1 AND 5),
  CONSTRAINT fk_module_rating_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_module_rating_course FOREIGN KEY (course_id) REFERENCES courses (id),
  CONSTRAINT fk_module_rating_module FOREIGN KEY (top_module_id) REFERENCES modules (id)
);

-- Report colours: red below feedbackRedBelow, green above feedbackAmberBelow, amber between.
INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'feedbackRedBelow', '70', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM site_settings WHERE setting_key = 'feedbackRedBelow');

INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'feedbackAmberBelow', '85', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM site_settings WHERE setting_key = 'feedbackAmberBelow');
