package com.gymtracker.dto;

import com.gymtracker.model.WorkoutLog;

import java.time.LocalDate;

/** Workout log responses omit the User entity, email, and credentials. */
public record WorkoutLogResponse(Long id, ExerciseResponse exercise, LocalDate workoutDate) {

    public static WorkoutLogResponse from(WorkoutLog workoutLog) {
        return new WorkoutLogResponse(
                workoutLog.getId(),
                ExerciseResponse.from(workoutLog.getExercise()),
                workoutLog.getWorkoutDate());
    }
}
