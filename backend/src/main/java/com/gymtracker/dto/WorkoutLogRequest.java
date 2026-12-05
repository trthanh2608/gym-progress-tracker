package com.gymtracker.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.time.LocalDate;

/** Creation accepts workout/set values, never a record ID or owner. */
@JsonIgnoreProperties({"id", "userId", "user"})
public class WorkoutLogRequest {

    private Long exerciseId;
    private LocalDate workoutDate;
    private Double weight;
    @JsonDeserialize(using = StrictIntegerDeserializer.class)
    private Integer reps;
    private ExerciseReference exercise;

    public WorkoutLogRequest() { }

    public WorkoutLogRequest(Long exerciseId, LocalDate workoutDate, Double weight, Integer reps) {
        this.exerciseId = exerciseId;
        this.workoutDate = workoutDate;
        this.weight = weight;
        this.reps = reps;
    }

    /** Retained for the legacy WorkoutRequest/WorkoutSubmissionRequest aliases; owner input is discarded. */
    public WorkoutLogRequest(Long ignoredUserId, Long exerciseId, LocalDate workoutDate, Double weight, Integer reps) {
        this(exerciseId, workoutDate, weight, reps);
    }

    public Long getExerciseId() {
        return exerciseId != null ? exerciseId : exercise == null ? null : exercise.getId();
    }

    public void setExerciseId(Long exerciseId) { this.exerciseId = exerciseId; }
    public LocalDate getWorkoutDate() { return workoutDate; }
    public void setWorkoutDate(LocalDate workoutDate) { this.workoutDate = workoutDate; }
    public Double getWeight() { return weight; }
    public void setWeight(Double weight) { this.weight = weight; }
    public Integer getReps() { return reps; }
    public void setReps(Integer reps) { this.reps = reps; }
    public ExerciseReference getExercise() { return exercise; }
    public void setExercise(ExerciseReference exercise) { this.exercise = exercise; }

    /** Legacy nested exercise input is an ID reference, not a catalog entity to save. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ExerciseReference {
        private Long id;

        public ExerciseReference() { }
        public ExerciseReference(Long id) { this.id = id; }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
    }
}
