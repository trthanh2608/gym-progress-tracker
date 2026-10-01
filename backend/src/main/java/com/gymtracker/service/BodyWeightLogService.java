package com.gymtracker.service;

import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.repository.BodyWeightLogRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class BodyWeightLogService {

    private final BodyWeightLogRepository bodyWeightLogRepository;

    public BodyWeightLogService(BodyWeightLogRepository bodyWeightLogRepository) {
        this.bodyWeightLogRepository = bodyWeightLogRepository;
    }

    public List<BodyWeightLog> getAllBodyWeightLogs() {
        return bodyWeightLogRepository.findAll();
    }

    public Optional<BodyWeightLog> getBodyWeightLogById(Long id) {
        return bodyWeightLogRepository.findById(id);
    }

    public BodyWeightLog createBodyWeightLog(BodyWeightLog bodyWeightLog) {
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
