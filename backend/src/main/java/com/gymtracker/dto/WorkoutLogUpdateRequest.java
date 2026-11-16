package com.gymtracker.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDate;

/** PUT can edit only the parent exercise/date. Ownership fields are detected and rejected by the service. */
@JsonIgnoreProperties({"id"})
public class WorkoutLogUpdateRequest {

    private Long exerciseId;
    private LocalDate workoutDate;
    private WorkoutLogRequest.ExerciseReference exercise;
    @JsonIgnore
    private boolean ownershipSupplied;

    public WorkoutLogUpdateRequest() { }

    public WorkoutLogUpdateRequest(Long exerciseId, LocalDate workoutDate) {
        this.exerciseId = exerciseId;
        this.workoutDate = workoutDate;
    }

    public Long getExerciseId() {
        return exerciseId != null ? exerciseId : exercise == null ? null : exercise.getId();
    }

    public void setExerciseId(Long exerciseId) { this.exerciseId = exerciseId; }
    public LocalDate getWorkoutDate() { return workoutDate; }
    public void setWorkoutDate(LocalDate workoutDate) { this.workoutDate = workoutDate; }
    public WorkoutLogRequest.ExerciseReference getExercise() { return exercise; }
    public void setExercise(WorkoutLogRequest.ExerciseReference exercise) { this.exercise = exercise; }

    @JsonSetter("userId")
    public void setUserId(JsonNode ignored) { ownershipSupplied = true; }

    @JsonSetter("user")
    public void setUser(JsonNode ignored) { ownershipSupplied = true; }

    @JsonIgnore
    public boolean hasOwnershipFields() { return ownershipSupplied; }
}
