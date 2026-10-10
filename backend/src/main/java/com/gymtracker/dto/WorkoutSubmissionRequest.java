package com.gymtracker.dto;

import java.time.LocalDate;

public class WorkoutSubmissionRequest extends WorkoutLogRequest {

    public WorkoutSubmissionRequest() {
        super();
    }

    public WorkoutSubmissionRequest(Long exerciseId, LocalDate workoutDate, Double weight, Integer reps) {
        super(exerciseId, workoutDate, weight, reps);
    }

    public WorkoutSubmissionRequest(Long userId, Long exerciseId, LocalDate workoutDate, Double weight, Integer reps) {
        super(userId, exerciseId, workoutDate, weight, reps);
    }
}
