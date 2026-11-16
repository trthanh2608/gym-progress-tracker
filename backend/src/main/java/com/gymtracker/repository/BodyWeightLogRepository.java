package com.gymtracker.repository;

import com.gymtracker.model.BodyWeightLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BodyWeightLogRepository extends JpaRepository<BodyWeightLog, Long> {
    List<BodyWeightLog> findByUser_IdOrderByLogDateDesc(Long userId);
    Optional<BodyWeightLog> findByIdAndUser_Id(Long id, Long userId);
}
