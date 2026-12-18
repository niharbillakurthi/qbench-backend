-- Content ADMIN may optionally read enquiries / student progress (default off).

INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'adminCanViewEnquiries', 'false', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM site_settings WHERE setting_key = 'adminCanViewEnquiries');

INSERT INTO site_settings (setting_key, setting_value, updated_at)
SELECT 'adminCanViewStudentProgress', 'false', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM site_settings WHERE setting_key = 'adminCanViewStudentProgress');
