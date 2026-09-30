package com.gymtracker.service;

import com.gymtracker.model.NutritionLog;
import com.gymtracker.repository.NutritionLogRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class NutritionLogService {

    private final NutritionLogRepository nutritionLogRepository;

    public NutritionLogService(NutritionLogRepository nutritionLogRepository) {
        this.nutritionLogRepository = nutritionLogRepository;
    }

    public List<NutritionLog> getAllNutritionLogs() {
        return nutritionLogRepository.findAll();
    }

    public Optional<NutritionLog> getNutritionLogById(Long id) {
        return nutritionLogRepository.findById(id);
    }

    public NutritionLog createNutritionLog(NutritionLog nutritionLog) {
        return nutritionLogRepository.save(nutritionLog);
    }
}
