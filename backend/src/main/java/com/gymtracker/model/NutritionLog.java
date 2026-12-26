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
 * NutritionLog JPA Entity representing a user's nutrition record for a specific date.
 */
@Entity
@Table(name = "nutrition_logs", indexes = {
        @Index(name = "idx_nutrition_logs_user_date", columnList = "user_id, log_date")
})
public class NutritionLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    private User user;

    private LocalDate logDate;
    private Double calories;
    private Double protein;
    private Double carbs;
    private Double fat;

    // No-argument constructor required by JPA
    public NutritionLog() {
    }

    // Constructor with user, logDate, calories, protein, carbs, and fat
    public NutritionLog(User user, LocalDate logDate, Double calories, Double protein, Double carbs, Double fat) {
        this.user = user;
        this.logDate = logDate;
        this.calories = calories;
        this.protein = protein;
        this.carbs = carbs;
        this.fat = fat;
    }

    // Constructor with all fields
    public NutritionLog(Long id, User user, LocalDate logDate, Double calories, Double protein, Double carbs, Double fat) {
        this.id = id;
        this.user = user;
        this.logDate = logDate;
        this.calories = calories;
        this.protein = protein;
        this.carbs = carbs;
        this.fat = fat;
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

    public LocalDate getLogDate() {
        return logDate;
    }

    public void setLogDate(LocalDate logDate) {
        this.logDate = logDate;
    }

    public Double getCalories() {
        return calories;
    }

    public void setCalories(Double calories) {
        this.calories = calories;
    }

    public Double getProtein() {
        return protein;
    }

    public void setProtein(Double protein) {
        this.protein = protein;
    }

    public Double getCarbs() {
        return carbs;
    }

    public void setCarbs(Double carbs) {
        this.carbs = carbs;
    }

    public Double getFat() {
        return fat;
    }

    public void setFat(Double fat) {
        this.fat = fat;
    }
}
