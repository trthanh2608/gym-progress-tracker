package com.gymtracker.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;

/** Only editable nutrition values are accepted; the service validates them before saving. */
@JsonIgnoreProperties({"id", "userId", "user"})
public class NutritionLogRequest {

    private LocalDate logDate;
    private Double calories;
    private Double protein;
    private Double carbs;
    private Double fat;

    public NutritionLogRequest() { }

    public NutritionLogRequest(LocalDate logDate, Double calories, Double protein, Double carbs, Double fat) {
        this.logDate = logDate;
        this.calories = calories;
        this.protein = protein;
        this.carbs = carbs;
        this.fat = fat;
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
