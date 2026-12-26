package com.gymtracker.service;

import com.gymtracker.dto.BodyWeightLogRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.model.User;
import com.gymtracker.repository.BodyWeightLogRepository;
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
public class BodyWeightLogService {

    private final BodyWeightLogRepository bodyWeightLogRepository;
    private final UserRepository userRepository;

    public BodyWeightLogService(BodyWeightLogRepository bodyWeightLogRepository, UserRepository userRepository) {
        this.bodyWeightLogRepository = bodyWeightLogRepository;
        this.userRepository = userRepository;
    }

    public List<BodyWeightLog> getAllBodyWeightLogs() {
        return getAllBodyWeightLogs(null, null, null);
    }

    public List<BodyWeightLog> getAllBodyWeightLogs(LocalDate from, LocalDate to, Integer limit) {
        ValidationBounds.validateDateRange(from, to);
        Pageable pageable = ValidationBounds.resolveListPageable(limit);
        return bodyWeightLogRepository.findOwnedFiltered(SecurityUtils.requireCurrentUserId(), from, to, pageable);
    }

    public BodyWeightLog getBodyWeightLogById(Long id) {
        return findOwnedLog(id, SecurityUtils.requireCurrentUserId());
    }

    @Transactional
    public BodyWeightLog createBodyWeightLog(BodyWeightLogRequest request) {
        Long userId = SecurityUtils.requireCurrentUserId();
        validate(request);
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Authentication required"));
        // Always insert a new entity; neither identity nor owner comes from request JSON.
        return bodyWeightLogRepository.save(new BodyWeightLog(owner, request.getLogDate(), request.getWeight()));
    }

    @Transactional
    public BodyWeightLog updateBodyWeightLog(Long id, BodyWeightLogRequest request) {
        BodyWeightLog existing = findOwnedLog(id, SecurityUtils.requireCurrentUserId());
        validate(request);
        existing.setLogDate(request.getLogDate());
        existing.setWeight(request.getWeight());
        return bodyWeightLogRepository.save(existing);
    }

    @Transactional
    public void deleteBodyWeightLog(Long id) {
        BodyWeightLog existing = findOwnedLog(id, SecurityUtils.requireCurrentUserId());
        bodyWeightLogRepository.delete(existing);
    }

    private BodyWeightLog findOwnedLog(Long id, Long userId) {
        // The same result for absent, foreign-owned, and ownerless records avoids disclosing existence.
        return bodyWeightLogRepository.findByIdAndUser_Id(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Body weight log not found"));
    }

    private void validate(BodyWeightLogRequest request) {
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        ValidationBounds.validateBodyWeight(request.getWeight());
        ValidationBounds.validateDate(request.getLogDate(), "Measurement date");
    }
}
