package com.gymtracker.model;

import com.fasterxml.jackson.annotation.JsonAlias;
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
 * BodyWeightLog JPA Entity representing a user's body weight record for a specific date.
 */
@Entity
@Table(name = "body_weight_logs", indexes = {
        @Index(name = "idx_body_weight_logs_user_date", columnList = "user_id, log_date")
})
public class BodyWeightLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    private User user;

    @JsonAlias({"measurementDate", "date"})
    private LocalDate logDate;
    private Double weight;

    // No-argument constructor required by JPA
    public BodyWeightLog() {
    }

    // Constructor with user, logDate, and weight
    public BodyWeightLog(User user, LocalDate logDate, Double weight) {
        this.user = user;
        this.logDate = logDate;
        this.weight = weight;
    }

    // Constructor with all fields
    public BodyWeightLog(Long id, User user, LocalDate logDate, Double weight) {
        this.id = id;
        this.user = user;
        this.logDate = logDate;
        this.weight = weight;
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

    public Double getWeight() {
        return weight;
    }

    public void setWeight(Double weight) {
        this.weight = weight;
    }

    public LocalDate getMeasurementDate() {
        return logDate;
    }

    public void setMeasurementDate(LocalDate measurementDate) {
        if (this.logDate == null) {
            this.logDate = measurementDate;
        }
    }
}
