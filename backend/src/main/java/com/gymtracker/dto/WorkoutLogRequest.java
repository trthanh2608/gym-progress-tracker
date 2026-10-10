package com.gymtracker.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.User;

import java.time.LocalDate;

public class WorkoutLogRequest {

    private Long exerciseId;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate workoutDate;

    private Double weight;
    private Integer reps;

    // Optional fields for flexibility and backward compatibility
    private Long userId;
    private User user;
    private Exercise exercise;

    public WorkoutLogRequest() {
    }

    public WorkoutLogRequest(Long exerciseId, LocalDate workoutDate, Double weight, Integer reps) {
        this.exerciseId = exerciseId;
        this.workoutDate = workoutDate;
        this.weight = weight;
        this.reps = reps;
    }

    public WorkoutLogRequest(Long userId, Long exerciseId, LocalDate workoutDate, Double weight, Integer reps) {
        this.userId = userId;
        this.exerciseId = exerciseId;
        this.workoutDate = workoutDate;
        this.weight = weight;
        this.reps = reps;
    }

    public Long getExerciseId() {
        if (exerciseId != null) {
            return exerciseId;
        }
        if (exercise != null) {
            return exercise.getId();
        }
        return null;
    }

    public void setExerciseId(Long exerciseId) {
        this.exerciseId = exerciseId;
    }

    public LocalDate getWorkoutDate() {
        return workoutDate;
    }

    public void setWorkoutDate(LocalDate workoutDate) {
        this.workoutDate = workoutDate;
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

    public Long getUserId() {
        if (userId != null) {
            return userId;
        }
        if (user != null) {
            return user.getId();
        }
        return null;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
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
}
