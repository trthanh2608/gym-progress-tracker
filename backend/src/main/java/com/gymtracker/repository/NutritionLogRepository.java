package com.gymtracker.repository;

import com.gymtracker.model.NutritionLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NutritionLogRepository extends JpaRepository<NutritionLog, Long> {
    List<NutritionLog> findByUser_IdOrderByLogDateDesc(Long userId);
    Optional<NutritionLog> findByIdAndUser_Id(Long id, Long userId);
}
