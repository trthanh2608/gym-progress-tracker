package com.gymtracker.model;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * WorkoutLog JPA Entity representing a workout record connecting a User with an Exercise on a specific date.
 */
@Entity
@Table(name = "workout_logs", indexes = {
        @Index(name = "idx_workout_logs_user_date", columnList = "user_id, workout_date")
})
public class WorkoutLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    private Exercise exercise;

    private LocalDate workoutDate;

    // No-argument constructor required by JPA
    public WorkoutLog() {
    }

    // Constructor with user, exercise, and workoutDate
    public WorkoutLog(User user, Exercise exercise, LocalDate workoutDate) {
        this.user = user;
        this.exercise = exercise;
        this.workoutDate = workoutDate;
    }

    // Constructor with all fields
    public WorkoutLog(Long id, User user, Exercise exercise, LocalDate workoutDate) {
        this.id = id;
        this.user = user;
        this.exercise = exercise;
        this.workoutDate = workoutDate;
    }

    // Getters and Setters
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
}
