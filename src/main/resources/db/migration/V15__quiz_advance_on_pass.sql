-- When a student passes a quiz, optionally offer / auto-advance to the next module.
ALTER TABLE quiz_settings
  ADD COLUMN advance_to_next_on_pass TINYINT(1) NOT NULL DEFAULT 1
    AFTER require_all_module_quizzes_passed;
