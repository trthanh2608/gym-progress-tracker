package com.gymtracker.dto;

import com.gymtracker.model.ExerciseSet;

/** Exercise set responses omit nested User and WorkoutLog entity graphs. */
public record ExerciseSetResponse(Long id, Long workoutLogId, Integer setNumber, Double weight, Integer reps) {

    public static ExerciseSetResponse from(ExerciseSet set) {
        Long workoutLogId = set.getWorkoutLog() == null ? null : set.getWorkoutLog().getId();
        return new ExerciseSetResponse(set.getId(), workoutLogId, set.getSetNumber(), set.getWeight(), set.getReps());
    }
}
