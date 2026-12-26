package com.gymtracker.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.gymtracker.model.BodyWeightLog;

import java.time.LocalDate;

/** Body weight responses omit the User entity, email, and credentials. */
public record BodyWeightLogResponse(Long id, LocalDate logDate, Double weight) {

    @JsonProperty("measurementDate")
    public LocalDate getMeasurementDate() {
        return logDate;
    }

    public static BodyWeightLogResponse from(BodyWeightLog log) {
        return new BodyWeightLogResponse(log.getId(), log.getLogDate(), log.getWeight());
    }
}
