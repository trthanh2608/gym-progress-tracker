package com.gymtracker.repository;

import com.gymtracker.model.NutritionLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NutritionLogRepository extends JpaRepository<NutritionLog, Long> {
}
