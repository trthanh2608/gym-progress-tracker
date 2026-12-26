package com.gymtracker.model;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * ExerciseSet JPA Entity representing one specific set performed during a WorkoutLog.
 */
@Entity
@Table(name = "exercise_sets", indexes = {
        @Index(name = "idx_exercise_sets_workout_set", columnList = "workout_log_id, set_number")
})
public class ExerciseSet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    private WorkoutLog workoutLog;

    private Integer setNumber;
    private Double weight;
    private Integer reps;

    // No-argument constructor required by JPA
    public ExerciseSet() {
    }

    // Constructor with workoutLog, setNumber, weight, and reps
    public ExerciseSet(WorkoutLog workoutLog, Integer setNumber, Double weight, Integer reps) {
        this.workoutLog = workoutLog;
        this.setNumber = setNumber;
        this.weight = weight;
        this.reps = reps;
    }

    // Constructor with all fields
    public ExerciseSet(Long id, WorkoutLog workoutLog, Integer setNumber, Double weight, Integer reps) {
        this.id = id;
        this.workoutLog = workoutLog;
        this.setNumber = setNumber;
        this.weight = weight;
        this.reps = reps;
    }

    // Getters and Setters
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public WorkoutLog getWorkoutLog() {
        return workoutLog;
    }

    public void setWorkoutLog(WorkoutLog workoutLog) {
        this.workoutLog = workoutLog;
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
}
