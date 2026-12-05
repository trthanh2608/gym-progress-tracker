package com.gymtracker.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ExerciseSetCreateRequest(Long workoutLogId, WorkoutReference workoutLog,
        Integer setNumber, Double weight, Integer reps) {

    public Long parentId() {
        if (workoutLogId != null) {
            return workoutLogId;
        }
        return workoutLog == null ? null : workoutLog.id();
    }

    // Legacy callers may submit a nested workout. Treat it solely as an ID reference.
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WorkoutReference(Long id) { }
}
