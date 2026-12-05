-- Independent synthetic legacy fixture. Foreign-key names can differ from V1.
CREATE TABLE exercises (id BIGINT AUTO_INCREMENT PRIMARY KEY, muscle_group VARCHAR(255), name VARCHAR(255))
    ENGINE=InnoDB ROW_FORMAT=DYNAMIC;
CREATE TABLE users (id BIGINT AUTO_INCREMENT PRIMARY KEY, email VARCHAR(255), password VARCHAR(255), username VARCHAR(255))
    ENGINE=InnoDB ROW_FORMAT=DYNAMIC;
CREATE TABLE workout_logs (id BIGINT AUTO_INCREMENT PRIMARY KEY, workout_date DATE, exercise_id BIGINT, user_id BIGINT,
    FOREIGN KEY (exercise_id) REFERENCES exercises(id), FOREIGN KEY (user_id) REFERENCES users(id))
    ENGINE=InnoDB ROW_FORMAT=DYNAMIC;
CREATE TABLE exercise_sets (id BIGINT AUTO_INCREMENT PRIMARY KEY, reps INT, set_number INT, weight DOUBLE, workout_log_id BIGINT,
    FOREIGN KEY (workout_log_id) REFERENCES workout_logs(id)) ENGINE=InnoDB ROW_FORMAT=DYNAMIC;
CREATE TABLE nutrition_logs (id BIGINT AUTO_INCREMENT PRIMARY KEY, calories DOUBLE, carbs DOUBLE, fat DOUBLE,
    log_date DATE, protein DOUBLE, user_id BIGINT, FOREIGN KEY (user_id) REFERENCES users(id)) ENGINE=InnoDB ROW_FORMAT=DYNAMIC;
CREATE TABLE body_weight_logs (id BIGINT AUTO_INCREMENT PRIMARY KEY, log_date DATE, weight DOUBLE, user_id BIGINT,
    FOREIGN KEY (user_id) REFERENCES users(id)) ENGINE=InnoDB ROW_FORMAT=DYNAMIC;
