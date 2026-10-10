package com.gymtracker.service;

import com.gymtracker.model.NutritionLog;
import com.gymtracker.repository.NutritionLogRepository;
import org.springframework.stereotype.Service;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.exception.ResourceNotFoundException;

import java.util.List;
import java.util.Optional;

@Service
public class NutritionLogService {

    private static final Long DEFAULT_USER_ID = 1L;

    private final NutritionLogRepository nutritionLogRepository;
    private final UserRepository userRepository;

    public NutritionLogService(NutritionLogRepository nutritionLogRepository, UserRepository userRepository) {
        this.nutritionLogRepository = nutritionLogRepository;
        this.userRepository = userRepository;
    }

    public List<NutritionLog> getAllNutritionLogs() {
        return nutritionLogRepository.findAll();
    }

    public Optional<NutritionLog> getNutritionLogById(Long id) {
        return nutritionLogRepository.findById(id);
    }

    public NutritionLog createNutritionLog(NutritionLog nutritionLog) {
        if (nutritionLog.getUser() == null) {
            User user = userRepository.findById(DEFAULT_USER_ID)
                    .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + DEFAULT_USER_ID));
            nutritionLog.setUser(user);
        }
        return nutritionLogRepository.save(nutritionLog);
    }

    public Optional<NutritionLog> updateNutritionLog(Long id, NutritionLog updatedNutritionLog) {
        Optional<NutritionLog> optionalNutritionLog = nutritionLogRepository.findById(id);
        if (optionalNutritionLog.isPresent()) {
            NutritionLog existingNutritionLog = optionalNutritionLog.get();
            existingNutritionLog.setUser(updatedNutritionLog.getUser());
            existingNutritionLog.setLogDate(updatedNutritionLog.getLogDate());
            existingNutritionLog.setCalories(updatedNutritionLog.getCalories());
            existingNutritionLog.setProtein(updatedNutritionLog.getProtein());
            existingNutritionLog.setCarbs(updatedNutritionLog.getCarbs());
            existingNutritionLog.setFat(updatedNutritionLog.getFat());
            return Optional.of(nutritionLogRepository.save(existingNutritionLog));
        }
        return Optional.empty();
    }

    public boolean deleteNutritionLog(Long id) {
        if (nutritionLogRepository.existsById(id)) {
            nutritionLogRepository.deleteById(id);
            return true;
        }
        return false;
    }
}
