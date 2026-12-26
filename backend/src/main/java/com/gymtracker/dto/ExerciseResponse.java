package com.gymtracker.dto;

import com.gymtracker.model.Exercise;

public record ExerciseResponse(Long id, String name, String muscleGroup) {

    public static ExerciseResponse from(Exercise exercise) {
        if (exercise == null) {
            return null;
        }
        return new ExerciseResponse(exercise.getId(), exercise.getName(), exercise.getMuscleGroup());
    }
}
