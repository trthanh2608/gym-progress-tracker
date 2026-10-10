package com.gymtracker.service;

import com.gymtracker.exception.BadRequestException;
import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.repository.BodyWeightLogRepository;
import com.gymtracker.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class BodyWeightLogService {

    private final BodyWeightLogRepository bodyWeightLogRepository;
    private final UserRepository userRepository;

    public BodyWeightLogService(BodyWeightLogRepository bodyWeightLogRepository) {
        this(bodyWeightLogRepository, null);
    }

    @Autowired
    public BodyWeightLogService(BodyWeightLogRepository bodyWeightLogRepository, UserRepository userRepository) {
        this.bodyWeightLogRepository = bodyWeightLogRepository;
        this.userRepository = userRepository;
    }

    public List<BodyWeightLog> getAllBodyWeightLogs() {
        return bodyWeightLogRepository.findAllByOrderByLogDateDesc();
    }

    public Optional<BodyWeightLog> getBodyWeightLogById(Long id) {
        return bodyWeightLogRepository.findById(id);
    }

    public BodyWeightLog createBodyWeightLog(BodyWeightLog bodyWeightLog) {
        if (bodyWeightLog == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        if (bodyWeightLog.getWeight() == null || bodyWeightLog.getWeight() <= 0) {
            throw new BadRequestException("Weight must be greater than 0");
        }
        if (bodyWeightLog.getLogDate() == null) {
            throw new BadRequestException("Measurement date is required");
        }
        if (bodyWeightLog.getUser() == null && userRepository != null) {
            userRepository.findById(1L).ifPresent(bodyWeightLog::setUser);
        }
        return bodyWeightLogRepository.save(bodyWeightLog);
    }

    public Optional<BodyWeightLog> updateBodyWeightLog(Long id, BodyWeightLog updatedBodyWeightLog) {
        Optional<BodyWeightLog> optionalBodyWeightLog = bodyWeightLogRepository.findById(id);
        if (optionalBodyWeightLog.isPresent()) {
            BodyWeightLog existingBodyWeightLog = optionalBodyWeightLog.get();
            existingBodyWeightLog.setUser(updatedBodyWeightLog.getUser());
            existingBodyWeightLog.setLogDate(updatedBodyWeightLog.getLogDate());
            existingBodyWeightLog.setWeight(updatedBodyWeightLog.getWeight());
            return Optional.of(bodyWeightLogRepository.save(existingBodyWeightLog));
        }
        return Optional.empty();
    }

    public boolean deleteBodyWeightLog(Long id) {
        if (bodyWeightLogRepository.existsById(id)) {
            bodyWeightLogRepository.deleteById(id);
            return true;
        }
        return false;
    }
}
