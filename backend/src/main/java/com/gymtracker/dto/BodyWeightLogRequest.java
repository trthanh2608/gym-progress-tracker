package com.gymtracker.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;

/** Only editable values are accepted. The service validates them before saving. */
@JsonIgnoreProperties({"id", "userId", "user"})
public class BodyWeightLogRequest {

    @JsonAlias({"measurementDate", "date"})
    private LocalDate logDate;
    private Double weight;

    public BodyWeightLogRequest() { }

    public BodyWeightLogRequest(LocalDate logDate, Double weight) {
        this.logDate = logDate;
        this.weight = weight;
    }

    public LocalDate getLogDate() {
        return logDate;
    }

    public void setLogDate(LocalDate logDate) {
        this.logDate = logDate;
    }

    public Double getWeight() {
        return weight;
    }

    public void setWeight(Double weight) {
        this.weight = weight;
    }
}
