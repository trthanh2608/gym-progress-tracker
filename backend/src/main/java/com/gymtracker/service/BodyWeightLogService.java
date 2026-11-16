package com.gymtracker.service;

import com.gymtracker.dto.BodyWeightLogRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.model.User;
import com.gymtracker.repository.BodyWeightLogRepository;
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
public class BodyWeightLogService {

    private final BodyWeightLogRepository bodyWeightLogRepository;
    private final UserRepository userRepository;

    public BodyWeightLogService(BodyWeightLogRepository bodyWeightLogRepository, UserRepository userRepository) {
        this.bodyWeightLogRepository = bodyWeightLogRepository;
        this.userRepository = userRepository;
    }

    public List<BodyWeightLog> getAllBodyWeightLogs() {
        return bodyWeightLogRepository.findByUser_IdOrderByLogDateDesc(currentUserId());
    }

    public BodyWeightLog getBodyWeightLogById(Long id) {
        return findOwnedLog(id, currentUserId());
    }

    @Transactional
    public BodyWeightLog createBodyWeightLog(BodyWeightLogRequest request) {
        Long userId = currentUserId();
        validate(request);
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Authentication required"));
        // Always insert a new entity; neither identity nor owner comes from request JSON.
        return bodyWeightLogRepository.save(new BodyWeightLog(owner, request.getLogDate(), request.getWeight()));
    }

    @Transactional
    public BodyWeightLog updateBodyWeightLog(Long id, BodyWeightLogRequest request) {
        BodyWeightLog existing = findOwnedLog(id, currentUserId());
        validate(request);
        existing.setLogDate(request.getLogDate());
        existing.setWeight(request.getWeight());
        return bodyWeightLogRepository.save(existing);
    }

    @Transactional
    public void deleteBodyWeightLog(Long id) {
        BodyWeightLog existing = findOwnedLog(id, currentUserId());
        bodyWeightLogRepository.delete(existing);
    }

    private BodyWeightLog findOwnedLog(Long id, Long userId) {
        // The same result for absent, foreign-owned, and ownerless records avoids disclosing existence.
        return bodyWeightLogRepository.findByIdAndUser_Id(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Body weight log not found"));
    }

    private Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof SessionUser user) || user.id() == null) {
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        }
        return user.id();
    }

    private void validate(BodyWeightLogRequest request) {
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        if (request.getWeight() == null || !Double.isFinite(request.getWeight()) || request.getWeight() <= 0) {
            throw new BadRequestException("Weight must be a finite number greater than 0");
        }
        if (request.getLogDate() == null) {
            throw new BadRequestException("Measurement date is required");
        }
    }
}
