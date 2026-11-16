package com.gymtracker.service;

import com.gymtracker.dto.NutritionLogRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.NutritionLog;
import com.gymtracker.model.User;
import com.gymtracker.repository.NutritionLogRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.SessionUser;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class NutritionLogService {

    private final NutritionLogRepository nutritionLogRepository;
    private final UserRepository userRepository;

    public NutritionLogService(NutritionLogRepository nutritionLogRepository, UserRepository userRepository) {
        this.nutritionLogRepository = nutritionLogRepository;
        this.userRepository = userRepository;
    }

    public List<NutritionLog> getAllNutritionLogs() {
        return nutritionLogRepository.findByUser_IdOrderByLogDateDesc(currentUserId());
    }

    public NutritionLog getNutritionLogById(Long id) {
        return findOwnedLog(id, currentUserId());
    }

    @Transactional
    public NutritionLog createNutritionLog(NutritionLogRequest request) {
        Long userId = currentUserId();
        validate(request);
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Authentication required"));
        // A new entity has no ID until persistence assigns it. JSON cannot choose its ID or owner.
        return nutritionLogRepository.save(new NutritionLog(owner, request.getLogDate(), request.getCalories(),
                request.getProtein(), request.getCarbs(), request.getFat()));
    }

    @Transactional
    public NutritionLog updateNutritionLog(Long id, NutritionLogRequest request) {
        NutritionLog existing = findOwnedLog(id, currentUserId());
        validate(request);
        existing.setLogDate(request.getLogDate());
        existing.setCalories(request.getCalories());
        existing.setProtein(request.getProtein());
        existing.setCarbs(request.getCarbs());
        existing.setFat(request.getFat());
        return nutritionLogRepository.save(existing);
    }

    @Transactional
    public void deleteNutritionLog(Long id) {
        NutritionLog existing = findOwnedLog(id, currentUserId());
        nutritionLogRepository.delete(existing);
    }

    private NutritionLog findOwnedLog(Long id, Long userId) {
        // Do not disclose whether a missing result exists for another user or has no owner.
        return nutritionLogRepository.findByIdAndUser_Id(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Nutrition log not found"));
    }

    private Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof SessionUser user) || user.id() == null) {
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        }
        return user.id();
    }

    private void validate(NutritionLogRequest request) {
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        if (request.getLogDate() == null) {
            throw new BadRequestException("Log date is required");
        }
        validateNutrient(request.getCalories(), "Calories");
        validateNutrient(request.getProtein(), "Protein");
        validateNutrient(request.getCarbs(), "Carbs");
        validateNutrient(request.getFat(), "Fat");
    }

    private void validateNutrient(Double value, String field) {
        if (value == null || !Double.isFinite(value) || value < 0) {
            throw new BadRequestException(field + " must be a finite number greater than or equal to 0");
        }
    }
}
