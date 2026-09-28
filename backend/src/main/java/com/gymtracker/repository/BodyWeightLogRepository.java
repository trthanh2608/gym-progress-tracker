package com.gymtracker.repository;

import com.gymtracker.model.BodyWeightLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BodyWeightLogRepository extends JpaRepository<BodyWeightLog, Long> {
}
