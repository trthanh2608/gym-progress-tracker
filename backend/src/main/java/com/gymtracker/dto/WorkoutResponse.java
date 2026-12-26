package com.gymtracker.dto;

import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.WorkoutLog;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

/**
 * Flattened workout history/submission response without nested User or duplicate JPA entity graphs.
 */
public class WorkoutResponse {

    private Long id;
    private ExerciseResponse exercise;
    private LocalDate workoutDate;
    private List<ExerciseSetResponse> sets;
    private Integer setNumber;
    private Long exerciseSetId;
    private Double weight;
    private Integer reps;

    public WorkoutResponse() {
    }

    public WorkoutResponse(WorkoutLog workoutLog, ExerciseSet exerciseSet) {
        this(workoutLog, exerciseSet == null ? List.of() : Collections.singletonList(exerciseSet));
    }

    public WorkoutResponse(WorkoutLog workoutLog, List<ExerciseSet> workoutSets) {
        if (workoutLog != null) {
            this.id = workoutLog.getId();
            this.exercise = ExerciseResponse.from(workoutLog.getExercise());
            this.workoutDate = workoutLog.getWorkoutDate();
        }
        List<ExerciseSet> safeSets = workoutSets == null ? List.of() : List.copyOf(workoutSets);
        this.sets = safeSets.stream().map(ExerciseSetResponse::from).toList();
        if (!safeSets.isEmpty()) {
            ExerciseSet first = safeSets.get(0);
            if (this.id == null) {
                this.id = first.getId();
            }
            // Keep the first set summary at top level for existing callers while exposing all sets in sets[].
            this.exerciseSetId = first.getId();
            this.setNumber = first.getSetNumber();
            this.weight = first.getWeight();
            this.reps = first.getReps();
        }
    }

    public String getExerciseName() {
        return exercise != null ? exercise.name() : null;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ExerciseResponse getExercise() {
        return exercise;
    }

    public void setExercise(ExerciseResponse exercise) {
        this.exercise = exercise;
    }

    public LocalDate getWorkoutDate() {
        return workoutDate;
    }

    public void setWorkoutDate(LocalDate workoutDate) {
        this.workoutDate = workoutDate;
    }

    public List<ExerciseSetResponse> getSets() {
        return sets;
    }

    public void setSets(List<ExerciseSetResponse> sets) {
        this.sets = sets;
    }

    public Integer getSetNumber() {
        return setNumber;
    }

    public void setSetNumber(Integer setNumber) {
        this.setNumber = setNumber;
    }

    public Long getExerciseSetId() {
        return exerciseSetId;
    }

    public void setExerciseSetId(Long exerciseSetId) {
        this.exerciseSetId = exerciseSetId;
    }

    public Double getWeight() {
        return weight;
    }

    public void setWeight(Double weight) {
        this.weight = weight;
    }

    public Integer getReps() {
        return reps;
    }

    public void setReps(Integer reps) {
        this.reps = reps;
    }
}
