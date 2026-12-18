-- Demo / quote enquiries from the public company site (/contact).
ALTER TABLE enquiries DROP CHECK chk_enquiry_type;
ALTER TABLE enquiries
  ADD CONSTRAINT chk_enquiry_type CHECK (type IN ('INDIVIDUAL', 'COLLEGE', 'DEMO', 'QUOTE'));
