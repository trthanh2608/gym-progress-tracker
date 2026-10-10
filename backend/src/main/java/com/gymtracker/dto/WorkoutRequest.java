package com.gymtracker.dto;

import java.time.LocalDate;

public class WorkoutRequest extends WorkoutLogRequest {

    public WorkoutRequest() {
        super();
    }

    public WorkoutRequest(Long exerciseId, LocalDate workoutDate, Double weight, Integer reps) {
        super(exerciseId, workoutDate, weight, reps);
    }

    public WorkoutRequest(Long userId, Long exerciseId, LocalDate workoutDate, Double weight, Integer reps) {
        super(userId, exerciseId, workoutDate, weight, reps);
    }
}
