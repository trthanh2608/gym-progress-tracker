package com.gymtracker.dto;

import java.time.LocalDate;

/**
 * Lightweight DTO representing a progress point for an exercise.
 * Contains the workout date, weight used and reps performed.
 */
public class ExerciseProgressPointDto {
    private LocalDate date;
    private Double weight;
    private Integer reps;

    public ExerciseProgressPointDto() {}

    public ExerciseProgressPointDto(LocalDate date, Double weight, Integer reps) {
        this.date = date;
        this.weight = weight;
        this.reps = reps;
    }

    public LocalDate getDate() {
        return date;
    }

    public void setDate(LocalDate date) {
        this.date = date;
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
