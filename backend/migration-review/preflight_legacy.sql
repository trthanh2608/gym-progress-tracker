-- Run with a SELECT-only account on an authorized disposable MySQL 8.0 copy.
-- Select the copy when connecting. Stop on the first error. Output contains no account values.
START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;

SELECT VERSION() AS server_version, @@session.sql_mode AS sql_mode,
       @@session.transaction_isolation AS isolation_level, @@innodb_page_size AS innodb_page_size,
       @@character_set_server AS server_charset, @@collation_server AS server_collation,
       @@character_set_connection AS connection_charset, @@collation_connection AS connection_collation;

SELECT schema_name, default_character_set_name, default_collation_name
FROM information_schema.schemata WHERE schema_name = DATABASE();

SELECT table_name, engine, row_format, table_collation
FROM information_schema.tables WHERE table_schema = DATABASE() ORDER BY table_name;

SELECT c.table_name, c.column_name, c.column_type, c.is_nullable, c.extra,
       c.character_set_name, c.collation_name, col.pad_attribute
FROM information_schema.columns c
LEFT JOIN information_schema.collations col ON col.collation_name = c.collation_name
WHERE c.table_schema = DATABASE() ORDER BY c.table_name, c.ordinal_position;

SELECT table_name, index_name, non_unique, seq_in_index, column_name, sub_part, index_type, expression
FROM information_schema.statistics WHERE table_schema = DATABASE()
ORDER BY table_name, index_name, seq_in_index;

SELECT k.table_name, k.constraint_name, k.column_name, k.ordinal_position,
       k.referenced_table_schema, k.referenced_table_name, k.referenced_column_name,
       r.delete_rule, r.update_rule
FROM information_schema.key_column_usage k
JOIN information_schema.referential_constraints r
  ON r.constraint_schema = k.constraint_schema AND r.table_name = k.table_name
 AND r.constraint_name = k.constraint_name
WHERE k.table_schema = DATABASE() AND k.referenced_table_name IS NOT NULL
ORDER BY k.table_name, k.constraint_name, k.ordinal_position;

-- Every collision query returns only the number of groups and affected rows.
-- SQL TRIM removes ordinary edge spaces. This screen is approximate for Java strip/setters.
WITH collisions AS (
    SELECT 'username.exact' AS metric, COUNT(*) AS group_size FROM users
    WHERE username IS NOT NULL GROUP BY CAST(username AS BINARY) HAVING COUNT(*) > 1
    UNION ALL
    SELECT 'email.exact', COUNT(*) FROM users
    WHERE email IS NOT NULL GROUP BY CAST(email AS BINARY) HAVING COUNT(*) > 1
    UNION ALL
    SELECT 'username.old_lookup', COUNT(*) FROM users
    WHERE username IS NOT NULL GROUP BY UPPER(username) HAVING COUNT(*) > 1
    UNION ALL
    SELECT 'email.old_lookup', COUNT(*) FROM users
    WHERE email IS NOT NULL GROUP BY UPPER(email) HAVING COUNT(*) > 1
    UNION ALL
    SELECT 'username.sql_space_and_case', COUNT(*) FROM users
    WHERE username IS NOT NULL GROUP BY CAST(UPPER(TRIM(username)) AS BINARY) HAVING COUNT(*) > 1
    UNION ALL
    SELECT 'email.sql_space_and_case', COUNT(*) FROM users
    WHERE email IS NOT NULL GROUP BY CAST(UPPER(TRIM(email)) AS BINARY) HAVING COUNT(*) > 1
), metrics AS (
    SELECT 'username.exact' AS metric UNION ALL SELECT 'email.exact'
    UNION ALL SELECT 'username.old_lookup' UNION ALL SELECT 'email.old_lookup'
    UNION ALL SELECT 'username.sql_space_and_case' UNION ALL SELECT 'email.sql_space_and_case'
)
SELECT m.metric, COUNT(c.group_size) AS duplicate_groups, COALESCE(SUM(c.group_size), 0) AS affected_rows
FROM metrics m LEFT JOIN collisions c ON c.metric = m.metric
GROUP BY m.metric ORDER BY m.metric;

SELECT 'users.username_missing_or_invalid' AS metric, COUNT(*) AS affected_rows FROM users
WHERE username IS NULL OR NOT REGEXP_LIKE(username, '[^[:space:]]') OR CHAR_LENGTH(username) > 255
UNION ALL SELECT 'users.username_null', COUNT(*) FROM users WHERE username IS NULL
UNION ALL SELECT 'users.email_null', COUNT(*) FROM users WHERE email IS NULL
UNION ALL SELECT 'users.email_missing_or_suspect', COUNT(*) FROM users
WHERE email IS NULL OR NOT REGEXP_LIKE(TRIM(email), '^[^@[:space:]]+@[^@[:space:]]+$')
   OR CHAR_LENGTH(TRIM(email)) > 254
UNION ALL SELECT 'users.credential_missing_or_invalid_shape', COUNT(*) FROM users
WHERE password IS NULL OR CHAR_LENGTH(password) <> 60
   OR NOT REGEXP_LIKE(password, '^[$]2[aby][$](0[4-9]|[12][0-9]|3[01])[$][./A-Za-z0-9]{53}$', 'c')
UNION ALL SELECT 'exercises.name_missing', COUNT(*) FROM exercises
WHERE name IS NULL OR NOT REGEXP_LIKE(name, '[^[:space:]]')
UNION ALL SELECT 'workout_logs.date_missing_or_zero', COUNT(*) FROM workout_logs
WHERE workout_date IS NULL OR CAST(workout_date AS CHAR) LIKE '0000-%' OR CAST(workout_date AS CHAR) LIKE '%-00%'
UNION ALL SELECT 'exercise_sets.measurement_missing_or_invalid', COUNT(*) FROM exercise_sets
WHERE set_number IS NULL OR set_number <= 0 OR weight IS NULL OR weight < 0 OR reps IS NULL OR reps <= 0
UNION ALL SELECT 'nutrition_logs.date_or_measurement_invalid', COUNT(*) FROM nutrition_logs
WHERE log_date IS NULL OR CAST(log_date AS CHAR) LIKE '0000-%' OR CAST(log_date AS CHAR) LIKE '%-00%'
   OR calories IS NULL OR calories < 0 OR protein IS NULL OR protein < 0 OR carbs IS NULL OR carbs < 0
   OR fat IS NULL OR fat < 0
UNION ALL SELECT 'body_weight_logs.date_or_weight_invalid', COUNT(*) FROM body_weight_logs
WHERE log_date IS NULL OR CAST(log_date AS CHAR) LIKE '0000-%' OR CAST(log_date AS CHAR) LIKE '%-00%'
   OR weight IS NULL OR weight <= 0;

SELECT 'workout_logs.user' AS relationship, COUNT(*) - COUNT(w.user_id) AS missing_reference,
       COUNT(w.user_id) - COUNT(u.id) AS dangling_reference
FROM workout_logs w LEFT JOIN users u ON u.id = w.user_id
UNION ALL SELECT 'workout_logs.exercise', COUNT(*) - COUNT(w.exercise_id), COUNT(w.exercise_id) - COUNT(e.id)
FROM workout_logs w LEFT JOIN exercises e ON e.id = w.exercise_id
UNION ALL SELECT 'exercise_sets.workout', COUNT(*) - COUNT(s.workout_log_id), COUNT(s.workout_log_id) - COUNT(w.id)
FROM exercise_sets s LEFT JOIN workout_logs w ON w.id = s.workout_log_id
UNION ALL SELECT 'nutrition_logs.user', COUNT(*) - COUNT(n.user_id), COUNT(n.user_id) - COUNT(u.id)
FROM nutrition_logs n LEFT JOIN users u ON u.id = n.user_id
UNION ALL SELECT 'body_weight_logs.user', COUNT(*) - COUNT(b.user_id), COUNT(b.user_id) - COUNT(u.id)
FROM body_weight_logs b LEFT JOIN users u ON u.id = b.user_id;

SELECT 'exercise_sets.parent_exists_without_resolved_owner' AS metric, COUNT(*) AS affected_rows
FROM exercise_sets s JOIN workout_logs w ON w.id = s.workout_log_id
LEFT JOIN users u ON u.id = w.user_id WHERE u.id IS NULL;

COMMIT;
