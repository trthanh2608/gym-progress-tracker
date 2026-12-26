package com.gymtracker.service;

import com.gymtracker.exception.BadRequestException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

/**
 * Shared validation bounds for numeric measurements, dates, and list query limits.
 */
public final class ValidationBounds {

    public static final LocalDate MIN_LOG_DATE = LocalDate.of(1900, 1, 1);
    public static final LocalDate MAX_LOG_DATE = LocalDate.of(2100, 12, 31);

    public static final double MAX_WORKOUT_WEIGHT_KG = 2_000.0;
    public static final int MAX_REPS = 10_000;
    public static final int MAX_SET_NUMBER = 1_000;

    public static final double MAX_BODY_WEIGHT_KG = 1_000.0;
    public static final double MAX_CALORIES = 50_000.0;
    public static final double MAX_MACRO_GRAMS = 10_000.0;

    public static final int DEFAULT_LIST_LIMIT = 1_000;
    public static final int MAX_LIST_LIMIT = 1_000;

    private ValidationBounds() {
    }

    public static void validateDate(LocalDate date, String fieldLabel) {
        if (date == null) {
            throw new BadRequestException(fieldLabel + " is required");
        }
        if (date.isBefore(MIN_LOG_DATE) || date.isAfter(MAX_LOG_DATE)) {
            throw new BadRequestException(
                    fieldLabel + " must be between " + MIN_LOG_DATE + " and " + MAX_LOG_DATE);
        }
    }

    public static void validateDateRange(LocalDate from, LocalDate to) {
        if (from != null && (from.isBefore(MIN_LOG_DATE) || from.isAfter(MAX_LOG_DATE))) {
            throw new BadRequestException(
                    "From date must be between " + MIN_LOG_DATE + " and " + MAX_LOG_DATE);
        }
        if (to != null && (to.isBefore(MIN_LOG_DATE) || to.isAfter(MAX_LOG_DATE))) {
            throw new BadRequestException(
                    "To date must be between " + MIN_LOG_DATE + " and " + MAX_LOG_DATE);
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new BadRequestException("From date must not be after to date");
        }
    }

    public static Pageable resolveListPageable(Integer limit) {
        if (limit == null) {
            return PageRequest.of(0, DEFAULT_LIST_LIMIT);
        }
        if (limit < 1 || limit > MAX_LIST_LIMIT) {
            throw new BadRequestException("Limit must be between 1 and " + MAX_LIST_LIMIT);
        }
        return PageRequest.of(0, limit);
    }

    public static void validateWorkoutWeight(Double weight) {
        if (weight == null || !Double.isFinite(weight) || weight < 0 || weight > MAX_WORKOUT_WEIGHT_KG) {
            throw new BadRequestException(
                    "Weight must be a finite number between 0 and " + (int) MAX_WORKOUT_WEIGHT_KG);
        }
    }

    public static void validateReps(Integer reps) {
        if (reps == null || reps <= 0 || reps > MAX_REPS) {
            throw new BadRequestException("Reps must be between 1 and " + MAX_REPS);
        }
    }

    public static void validateSetNumber(Integer setNumber, boolean required) {
        if (setNumber == null) {
            if (required) {
                throw new BadRequestException("Set number is required");
            }
            return;
        }
        if (setNumber <= 0 || setNumber > MAX_SET_NUMBER) {
            throw new BadRequestException("Set number must be between 1 and " + MAX_SET_NUMBER);
        }
    }

    public static void validateBodyWeight(Double weight) {
        if (weight == null || !Double.isFinite(weight) || weight <= 0 || weight > MAX_BODY_WEIGHT_KG) {
            throw new BadRequestException(
                    "Weight must be a finite number greater than 0 and at most " + (int) MAX_BODY_WEIGHT_KG);
        }
    }

    public static void validateNutrient(Double value, String field, double max) {
        if (value == null || !Double.isFinite(value) || value < 0 || value > max) {
            throw new BadRequestException(
                    field + " must be a finite number between 0 and " + (int) max);
        }
    }
}
