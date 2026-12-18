-- V13 titled MODULE quizzes with sort_order+1; sort_order is already 1-based.
UPDATE quizzes q
INNER JOIN modules m ON m.id = q.module_id
SET q.title = CONCAT(
  'Module ',
  COALESCE(NULLIF(m.custom_number, ''), CAST(m.sort_order AS CHAR)),
  ' quiz'
),
q.updated_at = UTC_TIMESTAMP(6)
WHERE q.kind = 'MODULE';
