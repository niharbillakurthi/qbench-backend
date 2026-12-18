-- Temporary password expiry + invite-link toggle (off until SMTP is ready).

ALTER TABLE users
  ADD COLUMN temp_password_expires_at datetime(6) NULL;

INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'inviteLinksEnabled', 'false', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (
    SELECT 1 FROM site_settings WHERE setting_key = 'inviteLinksEnabled'
);
