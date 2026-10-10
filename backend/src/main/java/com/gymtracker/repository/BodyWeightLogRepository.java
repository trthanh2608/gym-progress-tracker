package com.gymtracker.repository;

import com.gymtracker.model.BodyWeightLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BodyWeightLogRepository extends JpaRepository<BodyWeightLog, Long> {
    List<BodyWeightLog> findAllByOrderByLogDateDesc();
    List<BodyWeightLog> findAllByOrderByLogDateAsc();
}
