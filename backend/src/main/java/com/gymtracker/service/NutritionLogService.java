package com.gymtracker.service;

import com.gymtracker.dto.NutritionLogRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.NutritionLog;
import com.gymtracker.model.User;
import com.gymtracker.repository.NutritionLogRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.SecurityUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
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
        return getAllNutritionLogs(null, null, null);
    }

    public List<NutritionLog> getAllNutritionLogs(LocalDate from, LocalDate to, Integer limit) {
        ValidationBounds.validateDateRange(from, to);
        Pageable pageable = ValidationBounds.resolveListPageable(limit);
        return nutritionLogRepository.findOwnedFiltered(SecurityUtils.requireCurrentUserId(), from, to, pageable);
    }

    public NutritionLog getNutritionLogById(Long id) {
        return findOwnedLog(id, SecurityUtils.requireCurrentUserId());
    }

    @Transactional
    public NutritionLog createNutritionLog(NutritionLogRequest request) {
        Long userId = SecurityUtils.requireCurrentUserId();
        validate(request);
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Authentication required"));
        // A new entity has no ID until persistence assigns it. JSON cannot choose its ID or owner.
        return nutritionLogRepository.save(new NutritionLog(owner, request.getLogDate(), request.getCalories(),
                request.getProtein(), request.getCarbs(), request.getFat()));
    }

    @Transactional
    public NutritionLog updateNutritionLog(Long id, NutritionLogRequest request) {
        NutritionLog existing = findOwnedLog(id, SecurityUtils.requireCurrentUserId());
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
        NutritionLog existing = findOwnedLog(id, SecurityUtils.requireCurrentUserId());
        nutritionLogRepository.delete(existing);
    }

    private NutritionLog findOwnedLog(Long id, Long userId) {
        // Do not disclose whether a missing result exists for another user or has no owner.
        return nutritionLogRepository.findByIdAndUser_Id(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Nutrition log not found"));
    }

    private void validate(NutritionLogRequest request) {
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        ValidationBounds.validateDate(request.getLogDate(), "Log date");
        ValidationBounds.validateNutrient(request.getCalories(), "Calories", ValidationBounds.MAX_CALORIES);
        ValidationBounds.validateNutrient(request.getProtein(), "Protein", ValidationBounds.MAX_MACRO_GRAMS);
        ValidationBounds.validateNutrient(request.getCarbs(), "Carbs", ValidationBounds.MAX_MACRO_GRAMS);
        ValidationBounds.validateNutrient(request.getFat(), "Fat", ValidationBounds.MAX_MACRO_GRAMS);
    }
}
