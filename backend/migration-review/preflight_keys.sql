-- Run after V2 and the reviewed backfill. Counts only. Each metric must be zero before V3.
START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;

SELECT 'username.missing_or_empty_key' AS metric, COUNT(*) AS affected_rows FROM users
WHERE username_key IS NULL OR OCTET_LENGTH(username_key) = 0
UNION ALL SELECT 'email.missing_or_empty_key', COUNT(*) FROM users
WHERE email_key IS NULL OR OCTET_LENGTH(email_key) = 0
UNION ALL SELECT 'username.duplicate_key_rows', COALESCE(SUM(group_size), 0)
FROM (SELECT COUNT(*) AS group_size FROM users WHERE username_key IS NOT NULL
      GROUP BY username_key HAVING COUNT(*) > 1) username_groups
UNION ALL SELECT 'email.duplicate_key_rows', COALESCE(SUM(group_size), 0)
FROM (SELECT COUNT(*) AS group_size FROM users WHERE email_key IS NOT NULL
      GROUP BY email_key HAVING COUNT(*) > 1) email_groups;

COMMIT;
