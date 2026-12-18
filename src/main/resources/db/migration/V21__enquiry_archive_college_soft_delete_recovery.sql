-- Enquiry soft-archive, college soft-delete, super-admin recovery tokens.

ALTER TABLE enquiries
  ADD COLUMN deleted_at DATETIME(6) NULL AFTER updated_at,
  ADD COLUMN status_before_archive VARCHAR(30) NULL AFTER deleted_at;

ALTER TABLE enquiries DROP CHECK chk_enquiry_status;
ALTER TABLE enquiries
  ADD CONSTRAINT chk_enquiry_status CHECK (status IN (
    'NEW', 'CONTACTED', 'IN_DISCUSSION', 'ACCESS_GRANTED', 'NOT_PROCEEDING', 'ARCHIVED'));

CREATE INDEX idx_enquiry_deleted ON enquiries (deleted_at);

ALTER TABLE colleges
  ADD COLUMN deleted_at DATETIME(6) NULL AFTER created_at;

CREATE INDEX idx_college_deleted ON colleges (deleted_at);

ALTER TABLE auth_tokens DROP CHECK chk_auth_token_purpose;
ALTER TABLE auth_tokens
  ADD CONSTRAINT chk_auth_token_purpose CHECK (purpose IN ('INVITE', 'RESET', 'SUPERADMIN_RECOVERY'));
