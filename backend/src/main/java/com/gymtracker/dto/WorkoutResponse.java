package com.gymtracker.dto;

import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

public class WorkoutResponse {

    private Long id;
    private User user;
    private Exercise exercise;
    private LocalDate workoutDate;
    private ExerciseSet exerciseSet;
    private WorkoutLog workoutLog;
    private List<ExerciseSet> sets;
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
        this.workoutLog = workoutLog;
        if (workoutLog != null) {
            this.id = workoutLog.getId();
            this.user = workoutLog.getUser();
            this.exercise = workoutLog.getExercise();
            this.workoutDate = workoutLog.getWorkoutDate();
        }
        List<ExerciseSet> safeSets = workoutSets == null ? List.of() : List.copyOf(workoutSets);
        this.sets = safeSets;
        if (!safeSets.isEmpty()) {
            ExerciseSet first = safeSets.get(0);
            this.exerciseSet = first;
            if (this.id == null) {
                this.id = first.getId();
            }
            // Save the unique ID of the first set for legacy callers, while exposing all sets in sets[].
            this.exerciseSetId = first.getId();
            this.setNumber = first.getSetNumber();
            this.weight = first.getWeight();
            this.reps = first.getReps();
        }
    }

    public String getExerciseName() {
        return exercise != null ? exercise.getName() : null;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public Exercise getExercise() {
        return exercise;
    }

    public void setExercise(Exercise exercise) {
        this.exercise = exercise;
    }

    public LocalDate getWorkoutDate() {
        return workoutDate;
    }

    public void setWorkoutDate(LocalDate workoutDate) {
        this.workoutDate = workoutDate;
    }

    public ExerciseSet getExerciseSet() {
        return exerciseSet;
    }

    public void setExerciseSet(ExerciseSet exerciseSet) {
        this.exerciseSet = exerciseSet;
    }

    public WorkoutLog getWorkoutLog() {
        return workoutLog;
    }

    public void setWorkoutLog(WorkoutLog workoutLog) {
        this.workoutLog = workoutLog;
    }

    public List<ExerciseSet> getSets() {
        return sets;
    }

    public void setSets(List<ExerciseSet> sets) {
        this.sets = sets;
    }

    public Integer getSetNumber() {
        return setNumber;
    }

    public void setSetNumber(Integer setNumber) {
        this.setNumber = setNumber;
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

    /**
     * Returns the ID of the ExerciseSet (unique per set). May be null if no set was provided.
     */
    public Long getExerciseSetId() {
        return exerciseSetId;
    }
}
