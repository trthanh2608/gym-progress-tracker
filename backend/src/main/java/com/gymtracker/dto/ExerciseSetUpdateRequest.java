package com.gymtracker.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Only these fields can change after a set has been created. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExerciseSetUpdateRequest(Integer setNumber, Double weight, Integer reps) { }
