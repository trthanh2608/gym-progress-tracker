-- Read-only manifest for a separately authorized source snapshot or disposable restore.
-- Keep writes frozen between source manifest and dump. Compare unmodified InnoDB tables.
-- Run before any migration. Only table names, exact row counts and table checksums are returned.
SELECT 'users' AS table_name, COUNT(*) AS row_count FROM users
UNION ALL SELECT 'exercises', COUNT(*) FROM exercises
UNION ALL SELECT 'workout_logs', COUNT(*) FROM workout_logs
UNION ALL SELECT 'exercise_sets', COUNT(*) FROM exercise_sets
UNION ALL SELECT 'nutrition_logs', COUNT(*) FROM nutrition_logs
UNION ALL SELECT 'body_weight_logs', COUNT(*) FROM body_weight_logs
ORDER BY table_name;

CHECKSUM TABLE users, exercises, workout_logs, exercise_sets, nutrition_logs, body_weight_logs EXTENDED;
