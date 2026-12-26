-- Dev-only idempotent exercise catalog seed loaded explicitly by application-dev.yml.
INSERT INTO exercises (name, muscle_group)
SELECT catalog.name, catalog.muscle_group
FROM (
    SELECT 'Barbell Back Squat' AS name, 'Legs' AS muscle_group
    UNION ALL SELECT 'Romanian Deadlift', 'Posterior Chain'
    UNION ALL SELECT 'Barbell Bench Press', 'Chest'
    UNION ALL SELECT 'Dumbbell Shoulder Press', 'Shoulders'
    UNION ALL SELECT 'Lat Pulldown', 'Back'
    UNION ALL SELECT 'Seated Cable Row', 'Back'
    UNION ALL SELECT 'Dumbbell Biceps Curl', 'Biceps'
    UNION ALL SELECT 'Cable Triceps Pushdown', 'Triceps'
    UNION ALL SELECT 'Cable Crunch', 'Core'
) catalog
WHERE NOT EXISTS (SELECT 1 FROM exercises existing WHERE existing.name = catalog.name);
