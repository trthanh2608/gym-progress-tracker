-- Strategy B rehearsal. Explicit migration location, outside application resources.
-- Requires verified utf8mb4_0900_ai_ci source columns and connection, plus a clean UPPER() preflight.
ALTER TABLE users
    ADD COLUMN username_identity VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci
        GENERATED ALWAYS AS (UPPER(username)) VIRTUAL,
    ADD COLUMN email_identity VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci
        GENERATED ALWAYS AS (UPPER(email)) VIRTUAL,
    ADD CONSTRAINT uq_users_username_identity UNIQUE (username_identity),
    ADD CONSTRAINT uq_users_email_identity UNIQUE (email_identity);
