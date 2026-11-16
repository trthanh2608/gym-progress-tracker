package com.gymtracker.dto;

import com.gymtracker.model.NutritionLog;

import java.time.LocalDate;

/** Nutrition responses need no user entity, email, or credentials. */
public record NutritionLogResponse(Long id, LocalDate logDate, Double calories, Double protein,
        Double carbs, Double fat) {

    public static NutritionLogResponse from(NutritionLog log) {
        return new NutritionLogResponse(log.getId(), log.getLogDate(), log.getCalories(),
                log.getProtein(), log.getCarbs(), log.getFat());
    }
}
